import unittest
from pathlib import Path
root=Path(__file__).resolve().parents[1]/'app/src/main/java/com/sansim/app'
m=(root/'MainActivity.kt').read_text()
e=(root/'esim/EsimScreen.kt').read_text()
class CompactArchitecture(unittest.TestCase):
 def test_tabs(self): self.assertTrue('"tools" to L("工具")' in m and 'SimHubBottomNav(screen)' in m)
 def test_import_wired(self): self.assertTrue('onImportSimHub=' in m.split('"tools"->ToolsPage(')[1].split('"settings"->')[0])
 def test_dense_card_and_bank(self): self.assertTrue('CompactFace(' in m and 'aspectRatio(1.60f)' in m and 'longPressDraggableHandle()' in m)
 def test_filter(self): self.assertTrue('selectedTag' in m and 'DropdownMenu(' in m)
 def test_reader_first(self): self.assertTrue(e.index('ReaderPanel(')<e.index('showDownload = true') and 'initialized && !busy' in e and 'requestUsbPermission(it)' in e)
