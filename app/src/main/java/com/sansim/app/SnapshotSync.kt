package com.sansim.app

import android.content.Context
import com.sansim.app.data.model.App设置
import com.sansim.app.data.model.PhoneNumberRecord
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class Snapshot(
    val first: List<PhoneNumberRecord>, val second: App设置?,
    val revision: Long?, val deleted: Set<String>, val account: String
)

fun accountScope(settings: App设置): String {
    val origin = cleanCloudUrl(settings.cloudUrl)
    val identity = JSONArray().put(origin).put(cleanCloudApiKey(settings.cloudApiKey)).toString()
    return "pending_" + MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

fun pendingDeletes(ctx: Context, settings: App设置): Set<String> =
    ctx.getSharedPreferences(PREF,0).getStringSet(accountScope(settings),emptySet()).orEmpty().toSet()

fun acknowledgeDeletes(ctx: Context, settings: App设置, ids: Set<String>) {
    if (ids.isNotEmpty()) ctx.getSharedPreferences(PREF,0).edit()
        .putStringSet(accountScope(settings),pendingDeletes(ctx,settings) - ids).apply()
}

fun channelTestPayload(s: App设置, channel: String): String {
    val cfg = when(channel) {
        "telegram" -> JSONObject().put("botToken",s.botToken).put("chatId",s.chatId)
        "email" -> JSONObject().put("smtpHost",s.smtpHost).put("smtpPort",s.smtpPort)
            .put("smtpUser",s.smtpUser).put("smtpPass",s.smtpPass).put("smtpTo",s.smtpTo).put("smtpFrom",s.smtpFrom)
        else -> error("unknown channel")
    }
    return JSONObject().put("settings",cfg).toString()
}

fun snapshotBody(base: Snapshot, local: List<PhoneNumberRecord>, s: App设置,
                 pending: Set<String>, overwrite: Boolean): String {
    require(base.revision != null && base.account == accountScope(s))
    val deleted = base.deleted + pending
    val records = if (overwrite) local.filterNot { it.id in deleted }
                  else mergeRecords(base.first,local,deleted)
    val settings = settingsToJson(s).put("remindDays",s.remind天).apply { remove("cloudApiKey") }
    val array = JSONArray()
    records.forEach { array.put(recordToJson(it)) }
    return JSONObject().put("settings",settings).put("records",array)
        .put("baseRevision",base.revision).put("deletedIds",JSONArray(deleted.toList())).toString()
}

fun pushSnapshot(ctx: Context, base: Snapshot, local: List<PhoneNumberRecord>, s: App设置,
                 overwrite: Boolean = false, done: (Boolean,String)->Unit) {
    if (base.revision == null || base.account != accountScope(s)) {
        done(false,"云端未提供同步版本号或账号已变化，已停止上传，请更新服务或重新同步")
        return
    }
    val ids = pendingDeletes(ctx,s)
    if (local.isEmpty() && ids.isEmpty()) { done(false,"本地暂无号码"); return }
    val body = snapshotBody(base,local,s,ids,overwrite)
    cloudPost(s,"/api/sync",body) { ok,msg ->
        val accepted = ok && runCatching { JSONObject(msg).getLong("revision") >= base.revision }.getOrDefault(false)
        if (accepted) acknowledgeDeletes(ctx,s,ids)
        done(accepted, if(ok && !accepted) "服务未确认版本，请检查后重新同步" else msg)
    }
}
