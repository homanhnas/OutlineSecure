package com.outlinesecure.domain.model

enum class VerificationStatus {
    VERIFIED_PROTECTED,
    PROTECTED_FAIL_CLOSED,
    UNPROTECTED,
    UNVERIFIED,
    CHECKING
}

data class LockdownStatus(
    val alwaysOnStatus: VerificationStatus = VerificationStatus.UNVERIFIED,
    val lockdownStatus: VerificationStatus = VerificationStatus.UNVERIFIED,
    val supportedByOs: Boolean = false,
    val detail: String = ""
)

data class DiagnosticCheckItem(
    val id: String,
    val title: String,
    val status: VerificationStatus,
    val detail: String
)

data class SecurityDiagnosticsReport(
    val timestampEpochMs: Long,
    val vpnActive: Boolean,
    val tunnelTrafficVerified: VerificationStatus,
    val exitIpv4: String?,
    val ipv6Status: VerificationStatus,
    val dnsStatus: VerificationStatus,
    val activeDnsServers: List<String>,
    val lockdown: LockdownStatus,
    val checks: List<DiagnosticCheckItem>
)
