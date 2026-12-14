package com.example.nabdcoder.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun redactsCommonTokensAndSecretAssignments() {
        val source = """
            gh_token = "ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
            api_key: sk-abcdefghijklmnopqrstuvwxyz123456
            Authorization: Bearer abcdefghijklmnopqrstuvwxyz0123456789
            aws = AKIA1234567890ABCDEF
            password = "my long passphrase value"
            password = "123"
            credential: abc123
            AWS_SECRET_ACCESS_KEY=example-aws-secret
            GITHUB_PERSONAL_ACCESS_TOKEN=example-github-token
        """.trimIndent()

        val redacted = SecretRedactor.redact(source)

        assertFalse(redacted.contains("ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"))
        assertFalse(redacted.contains("sk-abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(redacted.contains("abcdefghijklmnopqrstuvwxyz0123456789"))
        assertFalse(redacted.contains("AKIA1234567890ABCDEF"))
        assertFalse(redacted.contains("my long passphrase value"))
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("\"123\""))
        assertFalse(redacted.contains("example-aws-secret"))
        assertFalse(redacted.contains("example-github-token"))
        assertTrue(redacted.contains("[REDACTED"))
    }

    @Test
    fun redactsPrivateKeyBlocks() {
        val source = """
            -----BEGIN PRIVATE KEY-----
            sample-private-material
            -----END PRIVATE KEY-----
        """.trimIndent()

        val redacted = SecretRedactor.redact(source)

        assertFalse(redacted.contains("sample-private-material"))
        assertTrue(redacted.contains("[REDACTED PRIVATE KEY]"))
    }
}
