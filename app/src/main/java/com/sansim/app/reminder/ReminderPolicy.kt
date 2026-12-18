package com.sansim.app.reminder

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Pure, timezone-aware reminder window rules shared by scheduling and delivery. */
object ReminderPolicy {
    private const val CATCH_UP_MILLIS = 1_000L

    private fun expiryDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw.take(10)) }.getOrNull()
    private fun safeTime(hour: Int, minute: Int): LocalTime =
        LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun nextTrigger(expiry: String, daysBefore: Int, hour: Int, minute: Int, now: Long, zone: ZoneId): Long? {
        val expiryDay = expiryDate(expiry) ?: return null
        val instant = Instant.ofEpochMilli(now)
        val today = instant.atZone(zone).toLocalDate()
        if (today.isAfter(expiryDay)) return null
        val startDay = expiryDay.minusDays(daysBefore.coerceIn(0, 3650).toLong())
        val configured = startDay.atTime(safeTime(hour, minute)).atZone(zone).toInstant().toEpochMilli()
        if (now < configured) return configured
        return now + CATCH_UP_MILLIS
    }

    fun shouldDeliver(expiry: String, daysBefore: Int, hour: Int, minute: Int, now: Long, zone: ZoneId): Boolean {
        val expiryDay = expiryDate(expiry) ?: return false
        val current = Instant.ofEpochMilli(now).atZone(zone)
        if (current.toLocalDate().isAfter(expiryDay)) return false
        val startDay = expiryDay.minusDays(daysBefore.coerceIn(0, 3650).toLong())
        val configured = startDay.atTime(safeTime(hour, minute)).atZone(zone).toInstant().toEpochMilli()
        return now >= configured
    }
}
