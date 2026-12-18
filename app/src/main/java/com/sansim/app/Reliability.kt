package com.sansim.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigDecimal
import java.net.URI
import java.util.Locale
import org.json.JSONObject

fun readBoundedHttpBody(input: java.io.InputStream, maxBytes: Int = 2 * 1024 * 1024): String {
    if (maxBytes < 0) throw IllegalArgumentException("negative body limit")
    val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        if (total > maxBytes - count) throw IOException("HTTP response exceeds size limit")
        output.write(buffer, 0, count)
        total += count
    }
    return String(output.toByteArray(), Charsets.UTF_8)
}

/** Existing saved amounts use hundredths; do not reinterpret historical data. */
object MoneyAmounts {
    private val decimal = Regex("[0-9]+(?:\\.[0-9]{0,2})?")

    fun parseMinor(text: String): Int? {
        val raw = text.trim()
        if (raw.isEmpty()) return 0
        if (raw.length > 24) return null
        val normalized = if (raw.startsWith(".")) "0$raw" else raw
        if (!decimal.matches(normalized)) return null
        return runCatching { BigDecimal(normalized).movePointRight(2).intValueExact() }
            .getOrNull()?.takeIf { it >= 0 }
    }

    fun formatMinor(value: Int): String = BigDecimal.valueOf(value.toLong(), 2).toPlainString()
}

data class CloudReply(val success: Boolean, val message: String)

object CloudProtocol {
    fun isSecureBase(raw: String): Boolean = runCatching {
        val uri = URI(raw.trim())
        val host = uri.host?.lowercase(Locale.ROOT) ?: return@runCatching false
        if (host.trimEnd('.') == "ccs.ziranaa.top" && uri.port == 16670) return@runCatching false
        if (uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) return@runCatching false
        if (uri.port != -1 && uri.port !in 1..65535) return@runCatching false
        when (uri.scheme?.lowercase(Locale.ROOT)) {
            "https" -> true
            "http" -> host in setOf("localhost", "127.0.0.1", "::1", "[::1]")
            else -> false
        }
    }.getOrDefault(false)

    fun interpret(status: Int, body: String, expectSnapshot: Boolean): CloudReply {
        if (status !in 200..299) return CloudReply(false, "HTTP $status: ${body.take(2048)}")
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: return CloudReply(false, "云端返回的不是有效 JSON，已停止同步")
        if (root.opt("ok") != true && (!expectSnapshot || root.has("ok"))) {
            return CloudReply(false, root.optString("message").ifBlank {
                root.optString("error").ifBlank { "云端未确认操作成功" }
            })
        }
        if (expectSnapshot) {
            val payload = if (root.has("payload")) root.optJSONObject("payload") else root
            val records = payload?.optJSONArray("records")
                ?: return CloudReply(false, "云端数据结构不兼容，已停止同步，未覆盖数据")
            if (payload.has("settings") && payload.opt("settings") != JSONObject.NULL && payload.optJSONObject("settings") == null) {
                return CloudReply(false, "云端设置格式无效，已停止同步")
            }
            if (root.has("revision")) {
                val revision = root.opt("revision")
                if ((revision !is Int && revision !is Long) || root.optLong("revision", -1) < 0)
                    return CloudReply(false, "同步版本号无效，已停止同步")
            }
            val deleted = payload.optJSONArray("deletedIds")
            if (payload.has("deletedIds") && deleted == null) return CloudReply(false, "删除记录无效")
            if (deleted != null) for (index in 0 until deleted.length()) {
                val id = deleted.opt(index)
                if (id !is String || id.isBlank() || id.length > 256) return CloudReply(false, "删除记录无效")
            }
            for (index in 0 until records.length()) {
                val record = records.optJSONObject(index)
                    ?: return CloudReply(false, "云端号码格式无效，已停止同步")
                val number = record.opt("number")
                if (number !is String || number.isBlank()) return CloudReply(false, "云端记录缺少号码，已停止同步")
            }
        }
        return CloudReply(true, body)
    }
}
