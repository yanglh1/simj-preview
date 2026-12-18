package com.sansim.app.reminder

import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.IDN
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class SmtpConfig(val host: String, val port: Int, val user: String, val password: String, val from: String, val to: String)
data class SmtpResult(val accepted: Boolean, val error: String? = null)

/** SMTP SSL delivery with bounded protocol replies and strict input validation. */
object SmtpProtocol {
    private const val MAX_LINE = 8192
    private const val MAX_LINES = 128
    private const val MAX_RESPONSE_BYTES = 262144
    private const val TIMEOUT_MILLIS = 15000

    private fun safeHeader(value: String, field: String): String {
        if (value.any { it == '\r' || it == '\n' || it == '\u0000' }) throw IOException("Invalid $field")
        return value
    }

    private fun safeMailbox(value: String, field: String): String {
        val v = safeHeader(value.trim(), field)
        if (v.isEmpty() || v.length > 320 || v.any { it.isWhitespace() || it == '<' || it == '>' }) throw IOException("Invalid $field")
        return v
    }

    internal fun isNumericAddress(host: String): Boolean {
        val value = host.trim()
        if (value.contains(':')) return true
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                (part.toIntOrNull()?.let { it in 0..255 } == true)
        }
    }

    private fun checkedEndpoint(cfg: SmtpConfig) {
        safeHeader(cfg.host, "host")
        if (cfg.host.isBlank() || cfg.host.any { it.isWhitespace() || it == '/' || it == '@' || it == '\\' }) throw IOException("Invalid SMTP host")
        if (cfg.port !in 1..65535) throw IOException("Invalid SMTP port")
        safeMailbox(cfg.user, "username")
        safeMailbox(cfg.from, "sender")
        safeMailbox(cfg.to, "recipient")
        if (cfg.password.isEmpty() || cfg.password.any { it == '\r' || it == '\n' || it == '\u0000' }) throw IOException("Invalid SMTP password")
    }

    private class DeadlineInputStream(input: InputStream, private val socket: Socket, private val deadlineNanos: Long) : FilterInputStream(input) {
        private fun arm() {
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0L) throw SocketTimeoutException("SMTP total response deadline")
            socket.soTimeout = ((remaining + 999_999L) / 1_000_000L).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        override fun read(): Int { arm(); return super.read() }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int { arm(); return super.read(buffer, offset, length) }
    }

    private class ReplyReader(private val input: InputStream) {
        var bytesRead = 0
        var linesRead = 0

        private fun readLine(): String {
            val bytes = ByteArrayOutputStream()
            while (true) {
                val next = input.read()
                if (next < 0) throw IOException("SMTP server closed before acceptance")
                bytesRead++
                if (bytesRead > MAX_RESPONSE_BYTES) throw IOException("SMTP response-size limit")
                if (next == '\n'.code) break
                if (next != '\r'.code) {
                    if (bytes.size() >= MAX_LINE) throw IOException("SMTP response line-size limit")
                    bytes.write(next)
                }
            }
            return bytes.toByteArray().toString(StandardCharsets.US_ASCII)
        }

        fun readReply(expectedCode: Int): String {
            var firstCode: String? = null
            val reply = StringBuilder()
            while (true) {
                if (++linesRead > MAX_LINES) throw IOException("SMTP reply line-count limit")
                val line = readLine()
                if (line.length !in 4..MAX_LINE || !line.take(3).all(Char::isDigit)) throw IOException("Malformed SMTP response")
                val code = line.substring(0, 3)
                if (code.toInt() != expectedCode) throw IOException("SMTP rejected command ($code)")
                if (firstCode != null && firstCode != code) throw IOException("Inconsistent SMTP multiline response")
                firstCode = code
                if (reply.isNotEmpty()) reply.append('\n')
                reply.append(line)
                if (line[3] == ' ') return reply.toString()
                if (line[3] != '-') throw IOException("Malformed SMTP continuation")
            }
        }
    }

    private fun exchange(input: InputStream, output: OutputStream, cfg: SmtpConfig, subject: String, body: String) {
        val writer = BufferedWriter(output.writer(StandardCharsets.UTF_8))
        val replies = ReplyReader(input)
        fun expect(code: Int) = replies.readReply(code)
        fun command(value: String, expected: Int) {
            if (value.any { it == '\r' || it == '\n' || it == '\u0000' }) throw IOException("Invalid SMTP command")
            writer.write(value); writer.write("\r\n"); writer.flush(); expect(expected)
        }
        expect(220)
        command("EHLO simj.local", 250)
        command("AUTH LOGIN", 334)
        command(Base64.getEncoder().encodeToString(cfg.user.toByteArray(StandardCharsets.UTF_8)), 334)
        command(Base64.getEncoder().encodeToString(cfg.password.toByteArray(StandardCharsets.UTF_8)), 235)
        command("MAIL FROM:<${cfg.from}>", 250)
        command("RCPT TO:<${cfg.to}>", 250)
        command("DATA", 354)

        val safeSubject = safeHeader(subject, "subject").replace(Regex("[\\p{Cntrl}&&[^\\t]]"), " ")
        val encodedSubject = "=?UTF-8?B?${Base64.getEncoder().encodeToString(safeSubject.toByteArray(StandardCharsets.UTF_8))}?="
        if (body.contains('\u0000')) throw IOException("Invalid body")
        val normalizedBody = body.replace("\r\n", "\n").replace('\r', '\n').replace(Regex("(?m)^\\."), "..")
        val wireBody = normalizedBody.replace("\n", "\r\n")
        val message = "From: <${cfg.from}>\r\nTo: <${cfg.to}>\r\nSubject: $encodedSubject\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n$wireBody\r\n."
        writer.write(message); writer.write("\r\n"); writer.flush()
        expect(250) // Acceptance is independent from QUIT cleanup.
        runCatching { writer.write("QUIT\r\n"); writer.flush(); expect(221) }
    }

    fun deliver(config: SmtpConfig, subject: String, body: String, timeoutMillis: Int = TIMEOUT_MILLIS): SmtpResult {
        checkedEndpoint(config)
        if (timeoutMillis !in 1000..60000) throw IOException("Invalid SMTP timeout")
        val deadline = System.nanoTime() + timeoutMillis.toLong() * 1_000_000L
        var accepted = false
        try {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            Socket().use { transport ->
                val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                transport.connect(InetSocketAddress(config.host, config.port), remaining)
                val secure = factory.createSocket(transport, config.host, config.port, true) as? SSLSocket
                    ?: throw IOException("TLS socket unavailable")
                secure.use { tls ->
                    tls.soTimeout = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    val parameters = tls.sslParameters
                    parameters.endpointIdentificationAlgorithm = "HTTPS"
                    val host = config.host.trim()
                    if (!isNumericAddress(host)) parameters.serverNames = listOf(SNIHostName(IDN.toASCII(host)))
                    tls.sslParameters = parameters
                    tls.startHandshake()
                    val input = DeadlineInputStream(tls.getInputStream(), tls, deadline)
                    exchange(input, tls.getOutputStream(), config, subject, body)
                    accepted = true
                }
            }
        } catch (error: Exception) {
            if (accepted) return SmtpResult(true)
            throw if (error is IOException) error else IOException("SMTP delivery failed", error)
        }
        return SmtpResult(true)
    }

    /** Stream harness for protocol regression tests; it never opens sockets. */
    fun send(input: InputStream, output: OutputStream, config: SmtpConfig, subject: String, body: String) {
        checkedEndpoint(config)
        exchange(input, output, config, subject, body)
    }
}
