package com.sansim.app.reminder

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReminderPolicyTest {
    private val zone = ZoneId.of("UTC")
    private fun at(day: String, hour: Int = 10): Long = LocalDate.parse(day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun futureReminderKeepsConfiguredTime() {
        assertEquals(at("2030-03-03", 9), ReminderPolicy.nextTrigger("2030-03-10", 7, 9, 0, at("2030-03-01"), zone))
    }
    @Test fun enteringAnExistingWindowGetsACatchupReminder() {
        val now = at("2030-03-09")
        assertEquals(now + 1000, ReminderPolicy.nextTrigger("2030-03-10", 7, 9, 0, now, zone))
    }
    @Test fun expiryDayStillAllowsCatchup() {
        val now = at("2030-03-10")
        assertEquals(now + 1000, ReminderPolicy.nextTrigger("2030-03-10", 7, 9, 0, now, zone))
    }
    @Test fun expiredRecordDoesNotSchedule() {
        assertNull(ReminderPolicy.nextTrigger("2030-03-09", 7, 9, 0, at("2030-03-10"), zone))
    }
    @Test fun invalidDateDoesNotCrashScheduling() {
        assertNull(ReminderPolicy.nextTrigger("bad date", 7, 9, 0, at("2030-03-10"), zone))
    }
    @Test fun zeroDayWindowStartsOnExpiryDay() {
        assertEquals(at("2030-03-10", 9), ReminderPolicy.nextTrigger("2030-03-10", 0, 9, 0, at("2030-03-09"), zone))
    }
    @Test fun receiverRejectsAnEarlyStaleAlarm() {
        assertFalse(ReminderPolicy.shouldDeliver("2030-03-10", 7, 18, 0, at("2030-03-03", 10), zone))
    }
    @Test fun receiverRejectsExpiredRecord() {
        assertFalse(ReminderPolicy.shouldDeliver("2030-03-09", 7, 9, 0, at("2030-03-10"), zone))
    }
    @Test fun receiverAcceptsInsideWindow() {
        assertTrue(ReminderPolicy.shouldDeliver("2030-03-10", 7, 9, 0, at("2030-03-09"), zone))
    }
    @Test fun localDeliveryReceiptIsStableAndExpiryScoped() {
        val first = ReminderDelivery.localReceiptKey("record-a", "2030-03-10")
        assertEquals(first, ReminderDelivery.localReceiptKey("record-a", "2030-03-10"))
        assertNotEquals(first, ReminderDelivery.localReceiptKey("record-a", "2030-03-11"))
        assertNotEquals(first, ReminderDelivery.localReceiptKey("record-b", "2030-03-10"))
    }
    @Test fun delimitedImportedTuplesHaveDistinctReceipts() {
        val firstId = "record|2030-03-10"
        val firstExpiry = "2030-03-11"
        val secondId = "record"
        val secondExpiry = "2030-03-10|2030-03-11"
        assertNotEquals(
            ReminderDelivery.localReceiptKey(firstId, firstExpiry),
            ReminderDelivery.localReceiptKey(secondId, secondExpiry)
        )
        assertNotEquals(
            ReminderDelivery.receiptKey(firstId, firstExpiry, "email"),
            ReminderDelivery.receiptKey(secondId, secondExpiry, "email")
        )
    }

    @Test fun invalidImportedTimeIsClamped() {
        val result = ReminderPolicy.nextTrigger("2030-03-10", 0, 99, 99, at("2030-03-09"), zone)
        assertEquals(LocalDate.parse("2030-03-10").atTime(23, 59).atZone(zone).toInstant().toEpochMilli(), result)
    }
    @Test fun dstOverlapCatchupAgreesWithDeliveryPolicy() {
        val newYork = ZoneId.of("America/New_York")
        val secondOneFifteen = java.time.Instant.parse("2030-11-03T06:15:00Z").toEpochMilli()
        val trigger = ReminderPolicy.nextTrigger("2030-11-03", 0, 1, 30, secondOneFifteen, newYork)
        assertEquals(secondOneFifteen + 1000, trigger)
        assertTrue(ReminderPolicy.shouldDeliver("2030-11-03", 0, 1, 30, trigger!!, newYork))
    }

    @Test fun excessiveReminderWindowIsClampedWithoutDateOverflow() {
        val result = ReminderPolicy.nextTrigger("2030-03-10", Int.MAX_VALUE, 9, 0, at("2030-03-01"), zone)
        assertNotNull(result)
    }
}
