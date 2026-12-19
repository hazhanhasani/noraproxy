"""Restyle the exact upstream mobile destinations without replacing any owners."""
from pathlib import Path


PAGES = {
    "RoutingSetting": ("Routing", "routing_settings_title"),
    "RoutingEdit": ("RoutingEditor", "routing_settings_rule_title"),
    "PerAppProxy": ("Applications", "per_app_proxy_settings"),
    "UserAsset": ("Assets", "title_user_asset_setting"),
    "UserAssetUrl": ("AssetEditor", "title_user_asset_add_url"),
    "Backup": ("Backup", "title_configuration_backup_restore"),
    "Logcat": ("Logs", "title_logcat"),
    "SubSetting": ("Subscriptions", "title_sub_setting"),
    "SubEdit": ("SubscriptionEditor", "title_sub_setting"),
    "About": ("About", "title_about"),
}
_SCAFFOLD = "    Scaffold(\n        contentWindowInsets = WindowInsets(0),\n        topBar = {\n            AppTopBar(\n"
_IMPORT = "import androidx.compose.material3.Scaffold\n"
_NAV = "            NavigationBarsSpacer()"


def _field(kind: str, argument: str, resource: str) -> str:
    return f"            {kind}(\n                {argument} = stringResource(R.string.{resource})"


def _row(drawable: str) -> str:
    return f"            SettingsMenuItem(\n                icon = painterResource(R.drawable.{drawable}),"


def _group_fields():
    return {
        "RoutingEdit": (
            ("RuleIdentity", _field("FormTextField", "label", "sub_setting_remarks"),
             "            Text(\n                text = stringResource(R.string.routing_settings_tips)"),
            ("RuleMatch", _field("FormTextField", "label", "routing_settings_domain"),
             "            Row(\n                modifier = Modifier\n                    .fillMaxWidth()\n                    .padding(end = 16.dp)"),
            ("RuleAction", "            Row(\n                modifier = Modifier\n                    .fillMaxWidth()\n                    .padding(end = 16.dp)",
             "            Spacer(modifier = Modifier.height(36.dp))"),
        ),
        "UserAssetUrl": (("AssetSource", "            FormTextField(", _NAV),),
        "Backup": (
            ("BackupFiles", _row("ic_backup_24dp"), _row("ic_delete_24dp")),
            ("BackupMaintenance", _row("ic_delete_24dp"), "            Spacer(modifier = Modifier.height(16.dp))"),
            ("BackupRemote", _row("ic_settings_24dp"), _NAV),
        ),
        "SubEdit": (
            ("SubscriptionIdentity", _field("FormTextField", "label", "sub_setting_remarks"),
             "            FormTextField(stringResource(R.string.sub_setting_user_agent)"),
            ("SubscriptionRequest", "            FormTextField(stringResource(R.string.sub_setting_user_agent)",
             _field("SettingsSwitchItem", "title", "sub_setting_enable")),
            ("SubscriptionUpdates", _field("SettingsSwitchItem", "title", "sub_setting_enable"),
             _field("SettingsSwitchItem", "title", "sub_allow_insecure_url")),
            ("SubscriptionTransport", _field("SettingsSwitchItem", "title", "sub_allow_insecure_url"), _NAV),
        ),
        "About": (
            ("AboutProject", _row("ic_source_code_24dp"), _row("ic_feedback_24dp")),
            ("AboutSupport", _row("ic_feedback_24dp"), "            VersionInfoBlock("),
            ("AboutVersion", "            VersionInfoBlock(", _NAV),
        ),
    }


def _wrap_groups(name: str, source: str) -> str:
    groups = _group_fields().get(name, ())
    if not groups:
        return source
    anchor = "    ) { innerPadding ->\n"
    if source.count(anchor) != 1:
        raise ValueError(f"Pinned mobile destination {name} has changed content ownership")
    prefix, fields = source.split(anchor, 1)
    bounds = []
    remaining = 0
    for group, start, end in groups:
        begin = fields.find(start, remaining)
        finish = fields.find(end, begin + 1)
        if begin < 0 or finish <= begin or fields.count(end) != 1:
            raise ValueError(f"Pinned mobile destination {name} has changed fields: {group}")
        bounds.append((group, begin, finish))
        remaining = finish
    for group, begin, finish in reversed(bounds):
        selected = fields[begin:finish]
        fields = (fields[:begin] + f"            NoraAdvancedGroup(NoraAdvancedSection.{group}) {{\n" +
                  "".join("    " + line if line.strip() else line for line in selected.splitlines(keepends=True)) +
                  "            }\n" + fields[finish:])
    return prefix + anchor + fields


def redesign_advanced_destination(name: str, source: str) -> str:
    page, title = PAGES[name]
    if (source.count(_IMPORT) != 1 or source.count(_SCAFFOLD) != 1 or
        (_SCAFFOLD + f"                title = stringResource(R.string.{title}),\n") not in source):
        raise ValueError(f"Pinned mobile destination {name} has changed scaffold or title")
    body = _wrap_groups(name, source)
    imports = ("import com.v2ray.ang.ui.main.NoraAdvancedDestination\n"
               "import com.v2ray.ang.ui.main.NoraAdvancedPage\n")
    if name in _group_fields():
        imports += ("import com.v2ray.ang.ui.main.NoraAdvancedGroup\n"
                    "import com.v2ray.ang.ui.main.NoraAdvancedSection\n")
    replacement = f"    NoraAdvancedDestination(\n        page = NoraAdvancedPage.{page},\n"
    if name in {"PerAppProxy", "Logcat"}:
        if source.count("isSearchActive = showSearch,") != 1:
            raise ValueError(f"Pinned mobile destination {name} has changed search ownership")
        replacement += "        showOverview = !showSearch,\n"
    return body.replace(_IMPORT, imports, 1).replace(
        _SCAFFOLD, replacement + _SCAFFOLD.split("\n", 1)[1], 1)


def apply_advanced_overlay(mobile_dir: Path) -> None:
    updates = {}
    for name in PAGES:
        path = mobile_dir / f"{name}Activity.kt"
        if not path.is_file():
            raise ValueError(f"Pinned mobile destination {name} is missing")
        updates[path] = redesign_advanced_destination(name, path.read_text(encoding="utf-8"))
    # Validate all ten destinations before modifying any.
    for path, content in updates.items():
        path.write_text(content, encoding="utf-8")
