"""Packaging and opt-in contracts for the community artwork and real native controls."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]

class NoraCommunityInviteTest(unittest.TestCase):
    def test_artwork_and_source_staged_by_native_pipeline(self):
        source = (ROOT / 'scripts/prepare_native_vpn.py').read_text()
        art = ROOT / 'native-vpn/assets/nora_community_aurora.webp'
        self.assertIn('native-vpn/NoraCommunityInvite.kt', source)
        self.assertIn('res/drawable-nodpi/nora_community_aurora.webp', source)
        data = art.read_bytes()
        self.assertEqual(data[:4], b'RIFF')
        self.assertEqual(data[8:12], b'WEBP')
        self.assertLess(len(data), 512 * 1024)

    def test_invite_is_opt_in_and_dismissible(self):
        screen = (ROOT / 'native-vpn/NoraMainScreen.kt').read_text()
        self.assertIn('var communityInviteVisible by rememberSaveable { mutableStateOf(false) }', screen)
        self.assertEqual(screen.count('communityInviteVisible = true'), 1)
        self.assertIn('"کانال رسمی نورا"', screen)
        self.assertIn('NoraCommunityInvite(onDismiss = { communityInviteVisible = false })', screen)
        invite = (ROOT / 'native-vpn/NoraCommunityInvite.kt').read_text()
        self.assertIn('https://t.me/noraproxy', invite)
        self.assertIn('"فعلاً نه"', invite)
        self.assertIn('"بستن دعوت کانال"', invite)
        self.assertIn('onDismissRequest = onDismiss', invite)
        self.assertIn('verticalScroll', invite)
        self.assertIn('Intent(Intent.ACTION_VIEW', invite)
        self.assertNotIn('rememberInfiniteTransition', invite)

    def test_latin_handle_and_safe_window_are_preserved_inside_rtl(self):
        invite = (ROOT / 'native-vpn/NoraCommunityInvite.kt').read_text()
        badge = invite.split('Text("@noraproxy"', 1)[1].split('Text("با نورا همراه بمانید"', 1)[0]
        self.assertIn('textDirection = TextDirection.Ltr', badge)
        self.assertIn('decorFitsSystemWindows = false', invite)
        self.assertIn('windowInsetsPadding(WindowInsets.safeDrawing)', invite)
        self.assertIn('isAppearanceLightStatusBars = false', invite)

if __name__ == '__main__':
    unittest.main()
