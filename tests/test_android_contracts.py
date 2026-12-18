"""Architectural guards for Android code paths not executable without a device."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / 'app/src/main/java/com/sansim/app/MainActivity.kt'
EUICC = ROOT / 'app/src/main/java/com/sansim/app/esim/EuiccManager.kt'


class AndroidSourceGuards(unittest.TestCase):
    def test_esim_never_changes_process_wide_tls_validation(self):
        text = EUICC.read_text()
        self.assertNotIn('setDefaultSSLSocketFactory', text)
        self.assertNotIn('setDefaultHostnameVerifier', text)
        self.assertNotIn('initTrustAllSsl', text)

    def test_raw_apdu_is_not_written_to_application_log(self):
        self.assertNotIn('apduTransmit ${command.hex()}', EUICC.read_text())

    def test_missing_cloud_endpoint_never_authorizes_upload(self):
        self.assertNotIn('msg.contains("404")', MAIN.read_text())
        self.assertNotIn('msg.contains("no cloud data"', MAIN.read_text())

    def test_absent_balance_is_not_replaced_by_invented_money(self):
        text = MAIN.read_text()
        self.assertNotIn('250.00 CNY', text)
        self.assertNotIn('4.50 USD', text)

    def test_debug_provider_authority_is_application_id_scoped(self):
        import xml.etree.ElementTree as ET
        root = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
        android = '{http://schemas.android.com/apk/res/android}'
        authorities = [p.get(android + 'authorities') for p in root.findall('application/provider')]
        self.assertIn('${applicationId}.fileprovider', authorities)

    def test_sensitive_preferences_are_not_in_automatic_cloud_backup(self):
        import xml.etree.ElementTree as ET
        application = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot().find('application')
        self.assertEqual(application.get('{http://schemas.android.com/apk/res/android}allowBackup'), 'false')

    def test_local_alarm_scheduler_cancels_stale_ids_and_uses_policy(self):
        text = MAIN.read_text()
        start = text.index('object ReminderScheduler')
        end = text.index('class ReminderReceiver', start)
        scheduler = text[start:end]
        self.assertIn('ReminderPolicy.nextTrigger', scheduler)
        self.assertIn('am.cancel', scheduler)
        self.assertIn('scheduled_reminder_ids', scheduler)
        self.assertIn('reminderEnabled', scheduler)

    def test_receiver_rechecks_reminder_policy_and_queues_durable_channels(self):
        text = MAIN.read_text()
        start = text.index('class ReminderReceiver')
        end = text.index('class BootReceiver', start)
        receiver = text[start:end]
        self.assertIn('ReminderPolicy.shouldDeliver', receiver)
        self.assertIn('ReminderDelivery.enqueue', receiver)
        self.assertNotIn('sendSmtpMail(s,subject,body)', receiver)
        self.assertNotIn('sendTelegram(s.botToken,s.chatId', receiver)

    def test_durable_delivery_worker_checks_current_record_and_master_switch(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/ReminderDelivery.kt'
        self.assertTrue(source.is_file(), 'durable, status-aware delivery worker missing')
        text = source.read_text()
        self.assertIn('CoroutineWorker', text)
        self.assertIn('ExistingWorkPolicy.KEEP', text)
        self.assertIn('reminderEnabled', text)
        self.assertIn('WorkManager', text)
        self.assertIn('delivery_sent_', text)

    def test_smtp_caller_does_not_report_success_before_smtp_acceptance(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/ReminderDelivery.kt'
        self.assertTrue(source.is_file(), 'SMTP worker missing')
        text = source.read_text()
        self.assertIn('SmtpProtocol.deliver', text)
        self.assertIn('Result.retry()', text)
        self.assertIn('.accepted', text)

    def test_smtp_transport_keeps_default_hostname_validating_tls(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/SmtpProtocol.kt'
        text = source.read_text()
        self.assertIn('startHandshake()', text)
        self.assertNotIn('trustAll', text.lower())
        self.assertNotIn('HostnameVerifier { _, _ -> true }', text)

    def test_smtp_delivery_has_socket_and_total_reply_bounds(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/SmtpProtocol.kt'
        text = source.read_text()
        self.assertIn('soTimeout', text)
        self.assertIn('DeadlineInputStream', text)
        self.assertIn('MAX_RESPONSE_BYTES', text)
        self.assertIn('MAX_LINES', text)

    def test_smtp_success_is_based_on_acceptance_not_quit(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/SmtpProtocol.kt'
        text = source.read_text()
        self.assertIn('expect(250) // Acceptance', text)
        self.assertIn('runCatching { writer.write("QUIT', text)

    def test_telegram_worker_uses_complete_size_bounded_response_reader(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/ReminderDelivery.kt'
        text = source.read_text()
        self.assertIn('readBoundedHttpBody(input, 65536)', text)
        self.assertNotIn('val count = input.read(bytes)', text)

    def test_receiver_enqueues_background_delivery_even_if_notification_throws(self):
        text = MAIN.read_text()
        start = text.index('class ReminderReceiver')
        end = text.index('class BootReceiver', start)
        receiver = text[start:end]
        self.assertIn('runCatching{NotificationHelper.notify', receiver)
        self.assertIn('ReminderDelivery.enqueue(ctx,r,s)', receiver)
        self.assertLess(receiver.index('runCatching{NotificationHelper.notify'), receiver.index('ReminderDelivery.enqueue(ctx,r,s)'))

    def test_notification_permission_denial_does_not_create_a_local_alarm_loop(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/ReminderDelivery.kt'
        self.assertIn('areNotificationsEnabled()', source.read_text())

    def test_notification_permission_recovery_reschedules_reminders(self):
        text = MAIN.read_text()
        start = text.index('class MainActivity:')
        activity = text[start:text.index('@Composable fun App', start)]
        self.assertIn('override fun onResume()', activity)
        self.assertIn('if (granted)', activity)
        self.assertGreaterEqual(activity.count('ReminderScheduler.schedule全部(this)'), 2)

    def test_master_switch_is_observed_before_network_delivery(self):
        source = ROOT / 'app/src/main/java/com/sansim/app/reminder/ReminderDelivery.kt'
        text = source.read_text()
        self.assertRegex(text, r'if\s*\(!?settings\.reminderEnabled\)')

    def test_schedule_identity_is_not_a_32bit_hash_of_record_id(self):
        text = MAIN.read_text()
        self.assertNotIn('PendingIntent.getBroadcast(ctx,r.id.hashCode()', text)

    def test_payment_draft_keeps_decimal_input_while_composing(self):
        text = MAIN.read_text()
        self.assertIn('var paymentInput by remember(init.id)', text)
        self.assertIn('MoneyAmounts.parseMinor(raw)', text)

    def test_cloud_http_response_body_is_size_bounded(self):
        text = MAIN.read_text()
        self.assertIn('readBoundedHttpBody(it)', text)
        self.assertIn('2 * 1024 * 1024', (ROOT / 'app/src/main/java/com/sansim/app/Reliability.kt').read_text())

    def test_corrupt_cloud_snapshot_cannot_be_parsed_as_an_empty_list(self):
        text = MAIN.read_text()
        start = text.index('fun parseCloudPayloadResponse')
        end = text.index('fun recordMergeKey', start)
        parser = text[start:end]
        self.assertNotIn('Pair(emptyList(),null)', parser)
        self.assertNotIn('.getOrElse{ Pair(emptyList(),null) }', parser)

    def test_corrupt_cloud_snapshot_stops_before_merge_or_replace(self):
        text = MAIN.read_text()
        self.assertIn('CloudProtocol.interpret', text)
        self.assertIn('expectSnapshot', (ROOT / 'app/src/main/java/com/sansim/app/Reliability.kt').read_text())

    def test_backups_include_user_controlled_secrets_and_are_not_sent_to_the_network(self):
        # The current app stores SMTP/TG keys in SharedPreferences; test backup rules
        # and local export's explicit secret policy before shipping test builds.
        manifest = (ROOT / 'app/src/main/AndroidManifest.xml').read_text()
        self.assertIn('allowBackup="false"', manifest)

    def test_eid_display_is_not_fabricated(self):
        self.assertNotIn('fakeEidForCard', MAIN.read_text())


if __name__ == '__main__':
    unittest.main()
