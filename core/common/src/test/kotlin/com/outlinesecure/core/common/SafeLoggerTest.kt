package com.outlinesecure.core.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLoggerTest {

    @Test
    fun `sanitize strips ss keys credentials and IP addresses`() {
        val raw = "Connecting with ss://Y2hhY2hhMjA6c2VjcmV0@203.0.113.42:8443/?prefix=%16%03&password=topsecret from 2001:db8::1"
        val sanitized = SafeLogger.sanitize(raw)

        assertFalse("Raw ss:// key leaked into logs", sanitized.contains("Y2hhY2hh"))
        assertFalse("Raw IPv4 leaked into logs", sanitized.contains("203.0.113.42"))
        assertFalse("Raw IPv6 leaked into logs", sanitized.contains("2001:db8::1"))
        assertFalse("Raw password leaked into logs", sanitized.contains("topsecret"))
        assertTrue(sanitized.contains("ss://[REDACTED]"))
    }
}
