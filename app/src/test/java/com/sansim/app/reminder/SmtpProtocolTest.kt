package com.sansim.app.reminder

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class SmtpProtocolTest {
    private val config = SmtpConfig("smtp.example.invalid", 465, "fixture@example.invalid", "test-placeholder", "fixture@example.invalid", "nobody@example.invalid")
    private val replies = listOf("220 ready", "250-feature", "250 AUTH LOGIN", "334 username", "334 password", "235 accepted", "250 sender", "250 recipient", "354 data", "250 queued")
    private fun execute(lines: List<String> = replies, subject: String = "test"): String {
        val input = ByteArrayInputStream((lines.joinToString("\r\n") + "\r\n").toByteArray(Charsets.US_ASCII))
        val output = ByteArrayOutputStream()
        SmtpProtocol.send(input, output, config, subject, "test body")
        return output.toString("US-ASCII")
    }
    @Test fun multilineEhloIsFullyConsumed() {
        val sent = execute()
        assertTrue(sent.contains("AUTH LOGIN\r\n"))
        assertTrue(sent.endsWith("\r\n.\r\nQUIT\r\n"))
        assertFalse(sent.contains(config.password))
    }
    @Test(expected = IOException::class) fun rejectedAuthenticationIsNotSuccess() {
        execute(replies.map { if (it == "235 accepted") "535 rejected" else it })
    }
    @Test(expected = IOException::class) fun rejectedRecipientIsNotSuccess() {
        execute(replies.map { if (it == "250 recipient") "550 rejected" else it })
    }
    @Test(expected = IOException::class) fun finalServerRejectionIsNotSuccess() {
        execute(replies.dropLast(1) + "451 retry later")
    }
    @Test(expected = IOException::class) fun eofBeforeAcceptanceIsNotSuccess() {
        execute(replies.dropLast(1))
    }
    @Test(expected = IOException::class) fun malformedReplyIsNotSuccess() {
        execute(listOf("not an SMTP greeting"))
    }
    @Test(expected = IOException::class) fun subjectCannotInjectAnotherHeader() {
        execute(subject = "test\r\nBcc: attacker@example.invalid")
    }
    @Test fun numericIpv4DoesNotRequestDnsSni() {
        assertTrue(SmtpProtocol.isNumericAddress("198.51.100.25"))
    }
    @Test fun numericIpv6DoesNotRequestDnsSni() {
        assertTrue(SmtpProtocol.isNumericAddress("2001:db8::1"))
    }
    @Test fun dnsHostnameReceivesSni() {
        assertFalse(SmtpProtocol.isNumericAddress("smtp.example.invalid"))
    }
    @Test fun malformedNumericHostIsNotTreatedAsAnIpLiteral() {
        assertFalse(SmtpProtocol.isNumericAddress("999.1.2.3"))
    }
    @Test fun multilineBodyAndDotStuffingArePreserved() {
        val input = ByteArrayInputStream((replies.joinToString("\r\n") + "\r\n").toByteArray(Charsets.US_ASCII))
        val output = ByteArrayOutputStream()
        SmtpProtocol.send(input, output, config, "test", "first line\r\n.secret line")
        val sent = output.toString("US-ASCII")
        assertTrue(sent.contains("first line\r\n..secret line"))
    }
    @Test(expected = IOException::class) fun replyLineLengthIsBounded() {
        execute(listOf("220 " + "x".repeat(9000)))
    }
    @Test(expected = IOException::class) fun replyLineCountIsBounded() {
        execute(listOf("220 ready") + List(140) { "250-more" } + "250 done")
    }
    @Test(expected = IOException::class) fun inconsistentMultilineReplyIsRejected() {
        execute(listOf("220 ready", "250-more", "550 rejected"))
    }
    @Test(expected = IOException::class) fun recipientCannotInjectCommands() {
        val bad = config.copy(to = "nobody@example.invalid\r\nDATA")
        SmtpProtocol.send(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), bad, "test", "test")
    }
}
