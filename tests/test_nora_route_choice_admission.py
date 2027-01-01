from pathlib import Path
import unittest

UI = (Path(__file__).resolve().parents[1] / 'native-vpn/NoraMainScreen.kt').read_text()

class RouteChoiceAdmissionTest(unittest.TestCase):
    def test_selection_commits_only_after_dispatch_admission_and_uses_current_exact_guid(self):
        handoff = UI.split('val selectActualServer:', 1)[1].split('LaunchedEffect(appState.selectedGroupId)', 1)[0]
        self.assertIn('(String) -> Boolean', handoff)
        self.assertIn('return@select false', handoff)
        choice = UI.split('fun chooseRoute(', 1)[1].split('val brand =', 1)[0]
        self.assertNotIn('it.countryCode == route.countryCode', choice)
        self.assertIn('it.launchable && it.guid == requested.guid', choice)
        self.assertLess(choice.index('selectActualServer(currentRoute.guid)'), choice.index('NoraRoutePreferences.save('))
        self.assertIn('if (!selectActualServer(currentRoute.guid))', choice)
        self.assertIn('mainViewModel.uiState.value.selectedGroupId == appState.selectedGroupId', choice)
        self.assertIn('!NoraForegroundSubscriptions.running.value', choice)
