"""Protect engine setting bindings while changing the mobile presentation."""
import unittest
from scripts.nora_settings_overlay import redesign_engine_settings

SECTIONS = (
    "ui", "vpn", "core", "mux", "fragment", "observatory", "advanced", "mode",
)
TITLES = {key: key for key in SECTIONS}
TITLES["advanced"] = "advanced"
FIXTURE = """package com.v2ray.ang.ui.mobile

import androidx.compose.material3.Scaffold

@Composable
fun SettingsScreen() {
    val scrollState = rememberScrollState()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
""" + "".join(
    f"    var {key}SettingsExpanded by rememberSaveable {{ mutableStateOf(true) }}\n"
    for key in SECTIONS
) + """
    Scaffold(
        topBar = { AppTopBar() }
    ) { innerPadding ->
        Column(
            modifier = Modifier.padding(innerPadding)
        ) {
""" + "".join(
    f"""            CollapsiblePreferenceGroupHeader(
                title = stringResource(R.string.title_{TITLES[key]}),
                expanded = {key}SettingsExpanded,
                onExpandedChange = {{ {key}SettingsExpanded = it }}
            )
            if ({key}SettingsExpanded) {{
                if (enabled) {{
                    SettingsSwitchItem(checked = {key}, onCheckedChange = {{ {key} = it }})
                }}
            }}

"""
    for key in SECTIONS
) + """            Spacer(modifier = Modifier.height(24.dp))
            NavigationBarsSpacer()
        }
    }
}
"""


class EngineSettingsOverlayTest(unittest.TestCase):
    def test_replaces_inherited_accordion_but_preserves_every_control_and_binding(self):
        result = redesign_engine_settings(FIXTURE)
        self.assertIn("NoraEngineSettings(isLoading, onBackClick)", result)
        self.assertNotIn("CollapsiblePreferenceGroupHeader", result)
        for key in SECTIONS:
            self.assertIn(f"NoraEngineSection.{key.title()} -> {{", result)
            self.assertIn(f"SettingsSwitchItem(checked = {key}, onCheckedChange = {{ {key} = it }})", result)
        self.assertEqual(result.count("if (enabled)"), len(SECTIONS))

    def test_shared_rows_apply_style_only_when_engine_opts_in(self):
        from scripts.nora_settings_overlay import redesign_engine_rows
        fixture = ("package com.v2ray.ang.ui.mobile.compose\n"
                   "private fun SettingsItemRow(\n"
                   "    val titleColor = if (enabled) MaterialTheme.colorScheme.onSurface\n"
                   "            .padding(16.dp),\n"
                   "        if (icon != null) {\n"
                   "                style = MaterialTheme.typography.bodyLarge,\n"
                   "        trailing?.invoke()\n")
        result = redesign_engine_rows(fixture)
        self.assertIn("val branded = LocalNoraEngineRows.current", result)
        self.assertIn("if (branded && icon == null)", result)
        self.assertIn("if (branded && onClick != null && trailing == null)", result)
        self.assertIn("trailing?.invoke()", result)
        with self.assertRaises(ValueError):
            redesign_engine_rows(fixture.replace("trailing?.invoke()", "changed()"))

    def test_refuses_missing_or_renamed_section_instead_of_dropping_preferences(self):
        with self.assertRaises(ValueError):
            redesign_engine_settings(FIXTURE.replace("if (vpnSettingsExpanded)", "if (changed)"))

    def test_refuses_unaccounted_content_between_sections(self):
        source = FIXTURE.replace("            Spacer(", "            UnmappedSetting()\n            Spacer(")
        with self.assertRaises(ValueError):
            redesign_engine_settings(source)


if __name__ == "__main__":
    unittest.main()
