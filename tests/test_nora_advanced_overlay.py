"""Contract checks for the pinned mobile Settings presentation overlay."""
import os
from pathlib import Path
import tempfile
import unittest

from scripts import nora_advanced_overlay as overlay

FIXTURE = """package com.v2ray.ang.ui.mobile

import androidx.compose.material3.Scaffold

@Composable
fun RoutingSettingScreen() {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.routing_settings_title),
                onBackClick = onBackClick,
                actions = { IconButton(onClick = onAddRule) { ExistingAction() } }
            )
        }
    ) { innerPadding ->
        LazyColumn(Modifier.padding(innerPadding)) { ExistingField() }
    }
}
"""


class AdvancedOverlayTest(unittest.TestCase):
    def test_mobile_routes_and_payload_survive_a_chrome_swap(self):
        changed = overlay.redesign_advanced_destination("RoutingSetting", FIXTURE)
        self.assertIn("NoraAdvancedDestination(\n        page = NoraAdvancedPage.Routing,", changed)
        for marker in ("AppTopBar(", "routing_settings_title", "onBackClick = onBackClick",
                       "IconButton(onClick = onAddRule)", "ExistingField()", "padding(innerPadding)"):
            self.assertIn(marker, changed)

    def test_rejects_moved_owner_and_does_not_partial_write(self):
        with self.assertRaises(ValueError):
            overlay.redesign_advanced_destination("RoutingSetting", FIXTURE.replace("routing_settings_title", "unknown"))
        with tempfile.TemporaryDirectory() as root:
            mobile = Path(root)
            path = mobile / "RoutingSettingActivity.kt"
            path.write_text(FIXTURE)
            with self.assertRaisesRegex(ValueError, "Pinned mobile destination"):
                overlay.apply_advanced_overlay(mobile)
            self.assertEqual(FIXTURE, path.read_text())

    def test_pinned_sources_preserve_all_primary_actions(self):
        checked_out = os.environ.get("NORA_PINNED_MOBILE_DIR")
        if not checked_out:
            self.skipTest("Set NORA_PINNED_MOBILE_DIR to the pinned upstream mobile source directory")
        mobile = Path(checked_out)
        for name, page in overlay.PAGES.items():
            source = (mobile / f"{name}Activity.kt").read_text()
            result = overlay.redesign_advanced_destination(name, source)
            self.assertEqual(result.count("NoraAdvancedDestination("), 1)
            self.assertIn(f"NoraAdvancedPage.{page[0]}", result)
            for line in source.splitlines():
                if any(marker in line for marker in ("onClick = ", "onValueChange = ",
                       "onCheckedChange = ", "onBackClick = ", "imePadding", "contentPadding",
                       "verticalScrollbar", "onSearchQueryChange", "onSearchClose", "collectAsStateWithLifecycle")):
                    self.assertIn(line.strip(), result)
