"""Restyle the pinned mobile engine settings without replacing preference owners."""
from pathlib import Path
import re


SECTIONS = ("ui", "vpn", "core", "mux", "fragment", "observatory", "advanced", "mode")

_ACCORDION = re.compile(
    r"^            CollapsiblePreferenceGroupHeader\(\n"
    r"                title = stringResource\(R\.string\.\w+\),\n"
    r"                expanded = (?P<id>\w+)SettingsExpanded,\n"
    r"                onExpandedChange = \{ (?P=id)SettingsExpanded = it \}\n"
    r"            \)\n"
    r"            if \((?P=id)SettingsExpanded\) \{\n"
    r"(?P<body>.*?)"
    r"^            \}\n(?:\n|(?=\Z))*",
    re.MULTILINE | re.DOTALL,
)


def redesign_engine_settings(source: str) -> str:
    top = "\n    Scaffold(\n"
    first_group = "            CollapsiblePreferenceGroupHeader(\n"
    bottom = "            Spacer(modifier = Modifier.height(24.dp))\n"
    if any(source.count(marker) != 1 for marker in (top, bottom)):
        raise ValueError("Pinned mobile settings layout changed")
    prefix, form = source.split(top)
    _, marker, groups = form.partition(first_group)
    if not marker:
        raise ValueError("Pinned mobile settings categories missing")
    groups, ending = (marker + groups).split(bottom)
    if ending.strip() != "NavigationBarsSpacer()\n        }\n    }\n}":
        raise ValueError("Unexpected content after pinned settings")
    matches = list(_ACCORDION.finditer(groups))
    if [m["id"] for m in matches] != list(SECTIONS) or "".join(m[0] for m in matches) != groups:
        raise ValueError("Pinned settings categories changed; preserve every control before reapplying")
    prefix = prefix.replace("import androidx.compose.material3.Scaffold\n",
        "import com.v2ray.ang.ui.main.NoraEngineSection\n"
        "import com.v2ray.ang.ui.main.NoraEngineSettings\n")
    for unused in (
        "androidx.compose.foundation.layout.Column", "androidx.compose.foundation.layout.Spacer",
        "androidx.compose.foundation.layout.WindowInsets", "androidx.compose.foundation.layout.fillMaxSize",
        "androidx.compose.foundation.layout.height", "androidx.compose.foundation.layout.padding",
        "androidx.compose.foundation.rememberScrollState", "androidx.compose.foundation.verticalScroll",
        "androidx.compose.ui.Modifier", "androidx.compose.ui.unit.dp",
        "com.v2ray.ang.ui.mobile.compose.AppTopBar",
        "com.v2ray.ang.ui.mobile.compose.CollapsiblePreferenceGroupHeader",
        "com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer",
        "com.v2ray.ang.ui.mobile.compose.verticalScrollbar",
    ):
        prefix = prefix.replace(f"import {unused}\n", "")
    prefix = prefix.replace("    val scrollState = rememberScrollState()\n", "")
    prefix, removed = re.subn(
        r"^    var \w+SettingsExpanded by rememberSaveable \{ mutableStateOf\((?:true|false)\) \}\n",
        "", prefix, flags=re.MULTILINE)
    if removed != len(SECTIONS):
        raise ValueError("Pinned settings accordion state changed")
    panels = "".join(
        f"            NoraEngineSection.{m['id'].title()} -> {{\n{m['body']}            }}\n"
        for m in matches
    )
    return prefix + "\n    NoraEngineSettings(isLoading, onBackClick) { section ->\n" + (
        "        when (section) {\n" + panels + "        }\n    }\n}\n"
    )


def apply_settings_overlay(path: Path):
    path.write_text(redesign_engine_settings(path.read_text(encoding="utf-8")), encoding="utf-8")
    shared = path.parent / "compose" / "SettingsItem.kt"
    shared.write_text(redesign_engine_rows(shared.read_text(encoding="utf-8")), encoding="utf-8")


def redesign_engine_rows(source: str) -> str:
    """Style shared rows only in the engine's scoped composition."""
    prefix, marker, row = source.partition("private fun SettingsItemRow(")
    if not marker:
        raise ValueError("Pinned shared settings row missing")
    package = "package com.v2ray.ang.ui.mobile.compose\n"
    if prefix.count(package) != 1:
        raise ValueError("Pinned shared settings row package changed")
    prefix = prefix.replace(package, package + "\n".join((
        "",
        "import com.v2ray.ang.ui.main.LocalNoraEngineRows",
        "import com.v2ray.ang.ui.main.NoraEngineRowMarker",
        "import com.v2ray.ang.ui.main.NoraEngineRowArrow",
        "",
    )))
    swaps = (
        ("    val titleColor = if (enabled) MaterialTheme.colorScheme.onSurface",
         "    val branded = LocalNoraEngineRows.current\n"
         "    val titleColor = if (enabled) MaterialTheme.colorScheme.onSurface"),
        ("            .padding(16.dp),",
         "            .padding(horizontal = 16.dp, vertical = if (branded) 12.dp else 16.dp),"),
        ("        if (icon != null) {",
         "        if (branded && icon == null) {\n"
         "            NoraEngineRowMarker(enabled)\n"
         "            Spacer(modifier = Modifier.width(12.dp))\n"
         "        }\n        if (icon != null) {"),
        ("                style = MaterialTheme.typography.bodyLarge,",
         "                style = if (branded) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,"),
        ("        trailing?.invoke()",
         "        trailing?.invoke()\n"
         "        if (branded && onClick != null && trailing == null) NoraEngineRowArrow()"),
    )
    for before, after in swaps:
        if before not in row:
            raise ValueError("Pinned shared settings row structure changed")
        row = row.replace(before, after, 1)
    return prefix + marker + row
