package com.sansim.app.reminder

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sansim.app.DataStore
import com.sansim.app.ReminderScheduler
import com.sansim.app.buildEmailBody
import com.sansim.app.data.model.App设置
import com.sansim.app.data.model.PhoneNumberRecord
import com.sansim.app.formatNumber
import com.sansim.app.readBoundedHttpBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object ReminderDelivery {
    private const val KEY_RECORD = "record_id"
    private const val KEY_EXPIRY = "expiry_date"
    private const val KEY_CHANNEL = "channel"
    private val networkConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private fun identityDigest(recordId: String, expiry: String, channel: String): String =
        digest(listOf(recordId, expiry, channel).joinToString("") { "${it.length}:$it" })

    private fun workName(recordId: String, expiry: String, channel: String) =
        "simj-reminder-$channel-${identityDigest(recordId, expiry, channel)}"
    fun enqueue(context: Context, record: PhoneNumberRecord, settings: App设置) {
        if (!settings.reminderEnabled) return
        val channels = buildList {
            if (settings.tgEnabled && settings.botToken.isNotBlank() && settings.chatId.isNotBlank()) add("telegram")
            if (settings.smtpEnabled && settings.smtpHost.isNotBlank() && settings.smtpTo.isNotBlank()) add("email")
        }
        channels.forEach { channel ->
            val request = OneTimeWorkRequestBuilder<ReminderDeliveryWorker>()
                .setInputData(workDataOf(KEY_RECORD to record.id, KEY_EXPIRY to record.expireDate, KEY_CHANNEL to channel))
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(workName(record.id, record.expireDate, channel), ExistingWorkPolicy.KEEP, request)
        }
    }

    internal fun receiptKey(recordId: String, expiry: String, channel: String) =
        "delivery_sent_${identityDigest(recordId, expiry, channel)}"

    internal fun localReceiptKey(recordId: String, expiry: String) =
        "local_reminder_sent_${identityDigest(recordId, expiry, "local")}"

    fun hasPendingDelivery(context: Context, record: PhoneNumberRecord, settings: App设置): Boolean {
        val prefs = context.getSharedPreferences(com.sansim.app.PREF, Context.MODE_PRIVATE)
        val pendingNotification = settings.notificationEnabled &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            !prefs.getBoolean(localReceiptKey(record.id, record.expireDate), false)
        val pendingTelegram = settings.tgEnabled && settings.botToken.isNotBlank() && settings.chatId.isNotBlank() &&
            !prefs.getBoolean(receiptKey(record.id, record.expireDate, "telegram"), false)
        val pendingEmail = settings.smtpEnabled && settings.smtpHost.isNotBlank() && settings.smtpTo.isNotBlank() &&
            !prefs.getBoolean(receiptKey(record.id, record.expireDate, "email"), false)
        return pendingNotification || pendingTelegram || pendingEmail
    }
}

class ReminderDeliveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val id = inputData.getString("record_id") ?: return@withContext Result.failure()
        val expiry = inputData.getString("expiry_date") ?: return@withContext Result.failure()
        val channel = inputData.getString("channel") ?: return@withContext Result.failure()
        if (channel != "telegram" && channel != "email") return@withContext Result.failure()

        val settings = runCatching { DataStore.load设置(context) }.getOrElse { return@withContext Result.retry() }
        if (!settings.reminderEnabled) return@withContext Result.success()
        val record = runCatching { DataStore.loadRecords(context).firstOrNull { it.id == id } }
            .getOrElse { return@withContext Result.retry() }
            ?: return@withContext Result.success()
        if (record.expireDate != expiry) return@withContext Result.success()
        if (!ReminderPolicy.shouldDeliver(expiry, settings.remind天, settings.remindHour, settings.remindMinute, System.currentTimeMillis(), ZoneId.systemDefault())) {
            ReminderScheduler.schedule全部(context)
            return@withContext Result.success()
        }

        val prefs = context.getSharedPreferences(com.sansim.app.PREF, Context.MODE_PRIVATE)
        val receipt = ReminderDelivery.receiptKey(id, expiry, channel)
        if (prefs.getBoolean(receipt, false)) return@withContext Result.success()
        try {
            val accepted = when (channel) {
                "telegram" -> {
                    if (!settings.tgEnabled || settings.botToken.isBlank() || settings.chatId.isBlank()) return@withContext Result.success()
                    sendTelegram(settings.botToken, settings.chatId, record, settings)
                }
                else -> {
                    if (!settings.smtpEnabled || settings.smtpHost.isBlank() || settings.smtpTo.isBlank()) return@withContext Result.success()
                    val sender = settings.smtpFrom.ifBlank { settings.smtpUser }
                    SmtpProtocol.deliver(
                        SmtpConfig(settings.smtpHost, settings.smtpPort, settings.smtpUser, settings.smtpPass, sender, settings.smtpTo),
                        "simJ 号码到期提醒：${record.operator.ifBlank { record.countryName }} ${record.countryCode} ${formatNumber(record.number)}",
                        buildEmailBody(record, settings)
                    ).accepted
                }
            }
            if (accepted) {
                val committed = prefs.edit().putBoolean(receipt, true).commit()
                if (committed) Result.success() else Result.retry()
            } else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun App设置.operatorLabel(record: PhoneNumberRecord): String = record.operator.ifBlank { record.countryName }

    private fun sendTelegram(token: String, chatId: String, record: PhoneNumberRecord, settings: App设置): Boolean {
        if (!Regex("^[0-9]{5,15}:[A-Za-z0-9_-]{20,}$").matches(token)) return false
        if (chatId.length > 128 || chatId.any { it == '\r' || it == '\n' }) return false
        val message = "⏰ Sim Jiang 到期提醒\n${record.flag} ${record.countryCode} ${formatNumber(record.number)} 将于 ${record.expireDate} 到期"
        val data = "chat_id=${URLEncoder.encode(chatId, "UTF-8")}&text=${URLEncoder.encode(message, "UTF-8")}".toByteArray(StandardCharsets.UTF_8)
        val connection = URL("https://api.telegram.org/bot$token/sendMessage").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
            connection.setFixedLengthStreamingMode(data.size)
            connection.outputStream.use { it.write(data) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input -> readBoundedHttpBody(input, 65536) }.orEmpty()
            if (status !in 200..299) return false
            return JSONObject(response).optBoolean("ok", false)
        } finally {
            connection.disconnect()
        }
    }
}
