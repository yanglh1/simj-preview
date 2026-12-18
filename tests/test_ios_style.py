"""Static checks of UI architecture. Device screenshots are checked separately."""
from pathlib import Path
import re, unittest

ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/sansim/app'
MAIN = (ROOT / 'MainActivity.kt').read_text()
ESIM = (ROOT / 'esim/EsimScreen.kt').read_text()
KIT = ROOT / 'ui/ios/IOSKit.kt'
class StyleChecks(unittest.TestCase):
    def test_shared_headers(self):
        for file in (MAIN, ESIM): self.assertIn('IOSHeader(', file)
    def test_no_default_controls(self):
        for p in (ROOT / 'MainActivity.kt', ROOT / 'esim/EsimScreen.kt', ROOT / 'esim/QrScanner.kt'):
            self.assertEqual([],re.findall(r'\b(?:AlertDialog|Switch|TopAppBar|OutlinedTextField|OutlinedButton|FloatingActionButton)\(',p.read_text()),str(p))
    def test_switch_accessibility(self):
        self.assertTrue(KIT.exists())
        for text in ['Role.Switch','toggleable(', 'LocalHapticFeedback','animateDpAsState']:
            self.assertIn(text,KIT.read_text())
    def test_update_dialog_uses_semantic_colors(self):
        self.assertNotIn('0xFFF2F3F7',(ROOT/'update/UpdateDialog.kt').read_text())
    def test_all_dialogs_in_theme(self):
        self.assertIn('IOSTheme(',MAIN)
        self.assertIn('IOSAlert(',MAIN)
        self.assertIn('IOSAlert(',ESIM)
        self.assertIn('IOSSheet(',ESIM)
    def test_dark_mode_detail_text(self):
        update=(ROOT/'update/UpdateDialog.kt').read_text()
        for page in [MAIN.split('fun 设置Page(')[1],update]:
            self.assertFalse(re.search(r'color\s*=\s*Color\(0xFF(?:374151|4B5563|111827)\)', page))
    def test_navigation_keeps_tabs(self):
        self.assertIn('SimHubBottomNav(screen)',MAIN)
        for tag in ('home','esim','settings'): self.assertIn('"'+tag+'" to',MAIN)
