package com.sansim.app

import org.junit.Assert.*
import org.junit.Test

class ReliabilityTest {
    @Test fun newInstallHasNoCloudDestination() {
        assertTrue(com.sansim.app.data.model.App设置().cloudUrl.isBlank())
        assertTrue(settingsFromJson(org.json.JSONObject()).cloudUrl.isBlank())
    }
    @Test fun importingOldBackupCannotStartCloudUpload() {
        val cfg = org.json.JSONObject().put("cloudEnabled",true).put("cloudAutoSync",true)
            .put("cloudUrl","https://ccs.ziranaa.top:16670").put("cloudApiKey","x".repeat(32))
        val records = org.json.JSONArray().put(org.json.JSONObject().put("number","123456"))
        val imported = parseRecordsJson(org.json.JSONObject().put("records",records).put("settings",cfg).toString())
        assertEquals(1,imported.first.size)
        val restored = requireNotNull(imported.second)
        assertFalse(restored.cloudEnabled)
        assertFalse(restored.cloudAutoSync)
        assertTrue(restored.cloudUrl.isBlank())
    }
    @Test fun retiredEndpointIsBlocked() {
        assertFalse(CloudProtocol.isSecureBase("https://CCS.ziranaa.top:16670/"))
        assertTrue(CloudProtocol.isSecureBase("https://backup.example.org"))
    }
    @Test fun restoringBackupDoesNotEnableAutoSync() {
        val local = com.sansim.app.data.model.App设置().apply { cloudUrl="https://example.org" }
        val cloud = com.sansim.app.data.model.App设置().apply { cloudAutoSync=true; cloudEnabled=true }
        val merged = mergeCloudSettings(local,cloud)
        assertFalse(merged.cloudAutoSync)
        assertFalse(merged.cloudEnabled)
        assertEquals(local.cloudUrl,merged.cloudUrl)
    }

    @Test fun deletedItemsStayDeleted() {
        val s = com.sansim.app.data.model.App设置()
        val a = com.sansim.app.data.model.PhoneNumberRecord(id="a",number="1",sortOrder=19)
        val b = a.copy(id="b",number="2")
        val snapshot = Snapshot(listOf(a,b),null,7,setOf("b"),accountScope(s))
        val obj = org.json.JSONObject(snapshotBody(snapshot,listOf(b),s,setOf("a"),false))
        assertEquals(0,obj.getJSONArray("records").length())
        assertEquals(2,obj.getJSONArray("deletedIds").length())
        assertEquals(7,obj.getInt("baseRevision"))
        assertFalse(obj.getJSONObject("settings").has("cloudApiKey"))
    }
    @Test fun syncKeepsSortOrder() {
        val s = com.sansim.app.data.model.App设置()
        val r = com.sansim.app.data.model.PhoneNumberRecord(id="a",number="1",sortOrder=19)
        val empty = Snapshot(emptyList(),null,0,emptySet(),accountScope(s))
        val body = snapshotBody(empty,listOf(r),s,emptySet(),false)
        assertEquals(19,parseCloudPayloadResponse(body,accountScope(s))!!.first.single().sortOrder)
    }
    @Test fun notificationTestOnlyUsesSelectedChannel() {
        val s = com.sansim.app.data.model.App设置()
        val tg = org.json.JSONObject(channelTestPayload(s,"telegram"))
        assertFalse(tg.has("records"))
        assertFalse(tg.getJSONObject("settings").has("smtpPass"))
        assertFalse(org.json.JSONObject(channelTestPayload(s,"email")).getJSONObject("settings").has("botToken"))
    }
    @Test(expected=IllegalArgumentException::class) fun crossAccountUploadRejected() {
        val s = com.sansim.app.data.model.App设置()
        snapshotBody(Snapshot(emptyList(),null,4,emptySet(),"other"),emptyList(),s,emptySet(),false)
    }
    @Test(expected=IllegalArgumentException::class) fun oldServerReadOnly() {
        val s = com.sansim.app.data.model.App设置()
        snapshotBody(Snapshot(emptyList(),null,null,emptySet(),accountScope(s)),emptyList(),s,emptySet(),false)
    }

    @Test fun malformedDeletionListStopsSync() {
        assertFalse(CloudProtocol.interpret(200, """{"ok":true,"payload":{"records":[],"deletedIds":[true]}}""", true).success)
    }
    @Test fun invalidRevisionStopsSync() {
        assertFalse(CloudProtocol.interpret(200, """{"ok":true,"revision":"invalid","payload":{"records":[]}}""", true).success)
    }
    @Test fun missingAcknowledgmentFails() {
        assertFalse(CloudProtocol.interpret(200, "{}", false).success)
    }

    @Test fun decimalAmountKeepsFraction() { assertEquals(30, MoneyAmounts.parseMinor("0.3")) }
    @Test fun hundredthsAreNotRoundedAway() { assertEquals(3, MoneyAmounts.parseMinor("0.03")) }
    @Test fun wholeUnitsUseHundredths() { assertEquals(600, MoneyAmounts.parseMinor("6")) }
    @Test fun blankAmountIsZero() { assertEquals(0, MoneyAmounts.parseMinor("")) }
    @Test fun leadingDecimalCanBeEntered() { assertEquals(30, MoneyAmounts.parseMinor(".3")) }
    @Test fun trailingDecimalCanBeEntered() { assertEquals(600, MoneyAmounts.parseMinor("6.")) }
    @Test fun maximumStoredAmountIsAccepted() { assertEquals(Int.MAX_VALUE, MoneyAmounts.parseMinor("21474836.47")) }
    @Test fun overflowIsRejected() { assertNull(MoneyAmounts.parseMinor("21474836.48")) }
    @Test fun excessPrecisionIsRejected() { assertNull(MoneyAmounts.parseMinor("0.001")) }
    @Test fun negativesAreRejected() { assertNull(MoneyAmounts.parseMinor("-1")) }
    @Test fun exponentNotationIsRejected() { assertNull(MoneyAmounts.parseMinor("1e3")) }
    @Test fun amountDisplayKeepsCents() { assertEquals("0.30", MoneyAmounts.formatMinor(30)) }

    @Test fun http200WithBusinessFailureIsFailure() {
        assertFalse(CloudProtocol.interpret(200, """{"ok":false,"message":"rejected"}""", false).success)
    }
    @Test fun missingEndpointIsNotAnEmptyAccount() {
        assertFalse(CloudProtocol.interpret(404, """{"ok":false}""", true).success)
    }
    @Test fun malformedSnapshotIsNotAnEmptyAccount() {
        assertFalse(CloudProtocol.interpret(200, """{"ok":true}""", true).success)
    }
    @Test fun invalidJsonIsFailure() {
        assertFalse(CloudProtocol.interpret(200, "<html>error</html>", true).success)
    }
    @Test fun explicitEmptySnapshotIsValid() {
        assertTrue(CloudProtocol.interpret(200, """{"ok":true,"payload":{"records":[],"settings":{}}}""", true).success)
    }
    @Test fun snapshotWithoutRequiredNumberIsRejected() {
        assertFalse(CloudProtocol.interpret(200, """{"ok":true,"payload":{"records":[{"id":"r1"}],"settings":{}}}""", true).success)
    }
    @Test(expected = java.io.IOException::class) fun oversizedCloudBodyIsRejected() {
        readBoundedHttpBody(java.io.ByteArrayInputStream(ByteArray(9)), 8)
    }
    @Test fun cloudBodyAtLimitIsAccepted() {
        assertEquals("12345678", readBoundedHttpBody(java.io.ByteArrayInputStream("12345678".toByteArray()), 8))
    }
    private fun fragmentedStream(bytes: ByteArray) = object : java.io.ByteArrayInputStream(bytes) {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, minOf(length, 3))
    }
    @Test fun fragmentedTelegramJsonIsReadToTheEnd() {
        val json = """{"ok":true,"result":{"message_id":17}}"""
        assertEquals(json, readBoundedHttpBody(fragmentedStream(json.toByteArray()), 65536))
    }
    @Test(expected = java.io.IOException::class) fun fragmentedTelegramBodyBeyondLimitIsRejected() {
        readBoundedHttpBody(fragmentedStream(ByteArray(65537) { 'x'.code.toByte() }), 65536)
    }
    @Test fun secureCloudBaseIsAccepted() { assertTrue(CloudProtocol.isSecureBase("https://example.invalid:8443")) }
    @Test fun plaintextRemoteCloudIsRejected() { assertFalse(CloudProtocol.isSecureBase("http://example.invalid")) }
    @Test fun loopbackDebugServerIsAccepted() { assertTrue(CloudProtocol.isSecureBase("http://127.0.0.1:8787")) }
    @Test fun userinfoInCloudBaseIsRejected() { assertFalse(CloudProtocol.isSecureBase("https://userinfo@example.invalid")) }
    @Test fun queryInCloudBaseIsRejected() { assertFalse(CloudProtocol.isSecureBase("https://example.invalid?target=")) }
}
