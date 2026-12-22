package com.outlinesecure.domain.usecase

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.OutlineCipher
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Strictly parses and validates Outline access keys (SIP002 and Legacy Shadowsocks URI).
 * - Rejects ssconf:// remote dynamic URLs to preserve Privacy by Design (zero remote fetches).
 * - Rejects weak/legacy stream ciphers (only AEAD ciphers are permitted).
 * - Rejects loopback or unspecified endpoints to prevent local routing loops.
 * - Preserves raw byte semantics for Outline DPI-evasion prefix query parameters.
 */
class ParseOutlineKeyUseCase {

    operator fun invoke(rawInput: String): AppResult<OutlineAccessKey> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Error("EMPTY_KEY", "Access key cannot be empty.")
        }

        if (trimmed.startsWith("ssconf://", ignoreCase = true)) {
            return AppResult.Error(
                "REMOTE_KEY_UNSUPPORTED",
                "Remote ssconf:// URLs are blocked for privacy. Paste a direct ss:// access key instead."
            )
        }

        if (!trimmed.startsWith("ss://", ignoreCase = true)) {
            return AppResult.Error("INVALID_SCHEME", "Access key must start with ss://")
        }

        val withoutScheme = trimmed.substring(5)
        if (withoutScheme.isBlank()) {
            return AppResult.Error("MALFORMED_KEY", "Access key contains no server details.")
        }

        val fragmentSplit = withoutScheme.split("#", limit = 2)
        val bodyAndQuery = fragmentSplit[0]
        val suggestedName = fragmentSplit.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
            ?.let { safeDecodeUrlText(it) }
            ?.trim()
            ?.take(64)

        val querySplit = bodyAndQuery.split("?", limit = 2)
        val authorityPart = querySplit[0].trimEnd('/')
        val rawQuery = querySplit.getOrNull(1).orEmpty()

        val prefixBytes = when (val prefixRes = extractPrefixBytes(rawQuery)) {
            is AppResult.Success -> prefixRes.data
            is AppResult.Error -> return prefixRes
        }

        return if (authorityPart.contains("@")) {
            parseSip002(authorityPart, prefixBytes, suggestedName)
        } else {
            parseLegacy(authorityPart, prefixBytes, suggestedName)
        }
    }

    private fun parseSip002(
        authority: String,
        prefixBytes: ByteArray,
        suggestedName: String?
    ): AppResult<OutlineAccessKey> {
        val atIndex = authority.lastIndexOf('@')
        val encodedUserInfo = authority.substring(0, atIndex)
        val hostPort = authority.substring(atIndex + 1)

        if (encodedUserInfo.isBlank() || hostPort.isBlank()) {
            return AppResult.Error("MALFORMED_SIP002", "Access key is missing credentials or host.")
        }

        val decodedUserInfo = decodeBase64Flexible(encodedUserInfo)
            ?: return AppResult.Error("INVALID_BASE64", "Credentials section is not valid Base64.")

        val userInfoText = String(decodedUserInfo, StandardCharsets.UTF_8)
        val colonIdx = userInfoText.indexOf(':')
        if (colonIdx <= 0 || colonIdx == userInfoText.lastIndex) {
            return AppResult.Error("MALFORMED_CREDENTIALS", "Key must contain method:password.")
        }

        val methodRaw = userInfoText.substring(0, colonIdx)
        val password = userInfoText.substring(colonIdx + 1)

        return buildValidatedKey(
            methodRaw = methodRaw,
            password = password,
            hostPort = hostPort,
            prefixBytes = prefixBytes,
            suggestedName = suggestedName
        )
    }

    private fun parseLegacy(
        encodedAuthority: String,
        prefixBytes: ByteArray,
        suggestedName: String?
    ): AppResult<OutlineAccessKey> {
        val decodedBytes = decodeBase64Flexible(encodedAuthority)
            ?: return AppResult.Error("INVALID_BASE64", "Legacy ss:// payload is not valid Base64.")

        val decodedText = String(decodedBytes, StandardCharsets.UTF_8)
        val atIndex = decodedText.lastIndexOf('@')
        if (atIndex <= 0 || atIndex == decodedText.lastIndex) {
            return AppResult.Error("MALFORMED_LEGACY", "Decoded access key is missing '@host:port'.")
        }

        val userInfo = decodedText.substring(0, atIndex)
        val hostPort = decodedText.substring(atIndex + 1)
        val colonIdx = userInfo.indexOf(':')
        if (colonIdx <= 0 || colonIdx == userInfo.lastIndex) {
            return AppResult.Error("MALFORMED_CREDENTIALS", "Decoded access key is missing method:password.")
        }

        val methodRaw = userInfo.substring(0, colonIdx)
        val password = userInfo.substring(colonIdx + 1)

        return buildValidatedKey(
            methodRaw = methodRaw,
            password = password,
            hostPort = hostPort,
            prefixBytes = prefixBytes,
            suggestedName = suggestedName
        )
    }

    private fun buildValidatedKey(
        methodRaw: String,
        password: String,
        hostPort: String,
        prefixBytes: ByteArray,
        suggestedName: String?
    ): AppResult<OutlineAccessKey> {
        val cipher = OutlineCipher.fromWireName(methodRaw)
            ?: return AppResult.Error(
                "UNSUPPORTED_CIPHER",
                "Unsupported or insecure cipher '$methodRaw'. Only AEAD ciphers (chacha20-ietf-poly1305, aes-256-gcm, aes-128-gcm) are allowed."
            )

        if (password.isBlank()) {
            return AppResult.Error("EMPTY_PASSWORD", "Access key password cannot be blank.")
        }

        val (host, port) = parseHostAndPort(hostPort)
            ?: return AppResult.Error("INVALID_ENDPOINT", "Server host or port is invalid.")

        if (!isSafeRemoteHost(host)) {
            return AppResult.Error(
                "UNSAFE_HOST",
                "Loopback or unspecified server addresses are not permitted."
            )
        }

        return AppResult.Success(
            OutlineAccessKey(
                host = host,
                port = port,
                cipher = cipher,
                password = password,
                prefixBytes = prefixBytes,
                suggestedName = suggestedName
            )
        )
    }

    private fun parseHostAndPort(raw: String): Pair<String, Int>? {
        val trimmed = raw.trim().trimEnd('/')
        val host: String
        val portStr: String

        if (trimmed.startsWith("[")) {
            val closeBracket = trimmed.indexOf(']')
            if (closeBracket <= 1) return null
            host = trimmed.substring(1, closeBracket)
            if (closeBracket + 2 > trimmed.length || trimmed[closeBracket + 1] != ':') return null
            portStr = trimmed.substring(closeBracket + 2)
        } else {
            val colonIdx = trimmed.lastIndexOf(':')
            if (colonIdx <= 0 || colonIdx == trimmed.lastIndex) return null
            host = trimmed.substring(0, colonIdx)
            portStr = trimmed.substring(colonIdx + 1)
        }

        val port = portStr.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        if (host.isBlank() || host.any { it.isWhitespace() || it == '/' || it == '@' }) return null

        return host to port
    }

    private fun isSafeRemoteHost(host: String): Boolean {
        val lower = host.lowercase()
        if (lower == "localhost" || lower == "0.0.0.0" || lower == "::" || lower == "::1") {
            return false
        }
        if (lower.startsWith("127.")) return false
        return true
    }

    private fun extractPrefixBytes(rawQuery: String): AppResult<ByteArray> {
        if (rawQuery.isBlank()) return AppResult.Success(ByteArray(0))
        val pairs = rawQuery.split('&')
        for (pair in pairs) {
            if (pair.isBlank()) continue
            val kv = pair.split('=', limit = 2)
            if (kv[0].equals("prefix", ignoreCase = true)) {
                val rawValue = kv.getOrNull(1).orEmpty()
                return decodeRawPercentEncodedBytes(rawValue)
            }
        }
        return AppResult.Success(ByteArray(0))
    }

    /**
     * Outline prefixes can contain arbitrary non-UTF8 octets encoded as %XX.
     * Decode byte-by-byte to avoid UTF-8 replacement character corruption.
     */
    private fun decodeRawPercentEncodedBytes(input: String): AppResult<ByteArray> {
        val out = ArrayList<Byte>(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%') {
                if (i + 2 >= input.length) {
                    return AppResult.Error("INVALID_PREFIX", "Incomplete percent-encoding in prefix parameter.")
                }
                val hex = input.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16)
                    ?: return AppResult.Error("INVALID_PREFIX", "Invalid hex byte '%$hex' in prefix parameter.")
                out.add(value.toByte())
                i += 3
            } else {
                val code = ch.code
                if (code > 0xFF) {
                    return AppResult.Error("INVALID_PREFIX", "Prefix parameter must contain ASCII or %XX bytes.")
                }
                out.add(code.toByte())
                i += 1
            }
        }
        if (out.size > 64) {
            return AppResult.Error("PREFIX_TOO_LONG", "Outline prefix exceeds safe maximum length (64 bytes).")
        }
        return AppResult.Success(out.toByteArray())
    }

    private fun decodeBase64Flexible(raw: String): ByteArray? {
        val cleaned = raw.trim().replace("\n", "").replace("\r", "")
        if (cleaned.isEmpty()) return null
        val standard = cleaned.replace('-', '+').replace('_', '/')
        val padded = when (standard.length % 4) {
            0 -> standard
            2 -> "$standard=="
            3 -> "$standard="
            else -> return null
        }
        return runCatching { Base64.getDecoder().decode(padded) }.getOrNull()
    }

    private fun safeDecodeUrlText(raw: String): String {
        return runCatching {
            URLDecoder.decode(raw, StandardCharsets.UTF_8.name())
        }.getOrDefault(raw)
    }
}
