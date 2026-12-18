"""Backdrop architecture only. Verify visuals separately on Android."""
from pathlib import Path
import unittest
app = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/sansim/app'
main = (app/'MainActivity.kt').read_text()
source = '\n'.join(f.read_text() for f in app.glob('*.kt'))
class GlassChecks(unittest.TestCase):
    def test_overlay_samples_real_content(self):
        self.assertTrue('rememberGraphicsLayer(' in source and 'drawLayer(' in source, 'missing sampled page layer')
        self.assertTrue('BlurEffect(' in source, 'missing blur')
        self.assertIn('SDK_INT >= 32', source, 'API 31 needs the non-RenderNode fallback')
        self.assertTrue('align(Alignment.BottomCenter)' in main, 'navigation must overlay content')
        self.assertNotIn('IOS.panel.copy(alpha=.94f)', main.split('fun GlassBar(')[1].split('fun SimHubTopBar(')[0])
