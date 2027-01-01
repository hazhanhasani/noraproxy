"""Exact public Android 0.4.0 -> 0.4.1-beta.1 through the app and OS confirmation."""
import hashlib
import os
from pathlib import Path
import re
import sys
import time

from nora_ui_smoke import APP, adb, capture, find, launch, reveal_setting, screen_tree

OLD = "0.4.0"
NEW = "0.4.1-beta.1"


def public_lane(lane):
    if lane == "full":
        return ("51cd5f155bdec3cf673d6a382934ca5f0df14279474a67298889f06fd118500b",
                "cb4df73e7b04780b8c0c7337f6e1d938fefdcd5c865691cee280847b8f85d834")
    if lane == "lite":
        return ("1bd874f1e49107190572b33697ab77ed581e05c64d04e0c8553c7daf5df7f228",
                "58a2bc5ce102c5389ef60ec385351ce21fb0df9590aea8b481dbbf4c2fc2354b")
    raise ValueError("unsupported_public_lane")


INSTALLERS = {"com.android.packageinstaller", "com.google.android.packageinstaller",
              "com.android.permissioncontroller", "com.google.android.permissioncontroller"}
DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩٫", "01234567890123456789.")
ERRORS = {
    "هش فایل یکسان نیست": "download_checksum",
    "حجم APK با اطلاعات به‌روزرسانی یکسان نیست": "download_size",
    "نوع بسته یا معماری نسخهٔ جدید": "package_abi",
    "فایل APK قابل شناسایی نیست": "package_archive",
    "پکیج اشتباه است": "package_name",
    "شمارهٔ نسخهٔ APK با نسخهٔ انتخاب‌شده": "package_version",
    "نسخه جدیدتر نیست": "package_version_code",
    "امضای برنامه تغییر کرده": "package_signer",
    "فایل نصب تغییر کرده": "install_recheck_checksum",
    "خطای آماده‌سازی نصب": "install_staging",
    "خطای نصب اندروید": "android_installer_failure",
    "بسته معتبر نیست": "android_package_invalid",
    "problem parsing the package": "android_package_invalid",
    "package appears to be invalid": "android_package_invalid",
}


def parse_identity(dump, packages):
    def value(key):
        matches = re.findall(r"^\s*" + key + r"=(.+)$", dump, re.M)
        assert matches, "missing_package_" + key
        return matches[0].strip()
    # Android 15 uses appId in dumpsys; the public shell command directly
    # supplies the UID for this package and the emulator's primary user.
    uids = re.findall(r"^package:" + re.escape(APP) + r"\s+uid:(\d+)\s*$", packages, re.M)
    assert len(uids) == 1, "package_uid_missing_or_ambiguous"
    return value("versionName"), value("firstInstallTime"), uids[0]


def identity():
    dump = adb("shell", "dumpsys", "package", APP)
    packages = adb("shell", "pm", "list", "packages", "--user", "0", "-U", APP)
    return parse_identity(dump, packages)


def known_error(nodes):
    labels = [node.get("text", "").lower() for node in nodes.iter("node")
              if node.get("package") in INSTALLERS | {APP}]
    return next((code for phrase, code in ERRORS.items() if any(phrase in l for l in labels)), None)


def until(stage, accepts, seconds=100):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        nodes = screen_tree()
        result = accepts(nodes)
        if result is not None and result is not False:
            return result
        if reason := known_error(nodes):
            raise AssertionError(stage + ":" + reason)
        time.sleep(0.5)
    raise AssertionError(stage + ":timeout")


def nodes_matching(tree, packages, labels):
    return [n for n in tree.iter("node") if n.get("package") in packages and n.get("enabled") == "true"
            and (n.get("text", "") in labels or n.get("content-desc", "") in labels)]


def tap(node):
    x, y, u, v = map(int, re.findall(r"\d+", node.get("bounds", "")))
    assert u > x and v > y, "empty_tap_target"
    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
    time.sleep(.65)


def update_control(root, label):
    def normalized(text):
        return " ".join(text.replace("\u200c", "").split())

    title = normalized(label)
    matched = []
    for node in root.iter("node"):
        if node.get("package") != APP or node.get("enabled") == "false":
            continue
        labels = [normalized(node.get(key, "")) for key in ("text", "content-desc")]
        if not any(value == title or value.startswith((title + ", ", title + "، ")) for value in labels):
            continue
        rect = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        if len(rect) == 4 and rect[2] > rect[0] and rect[3] > rect[1]:
            matched.append(((node.get("clickable") == "true", (rect[2]-rect[0])*(rect[3]-rect[1])), node))
    return max(matched, default=(None, None), key=lambda pair: pair[0])[1]


def update_view_scroll(root):
    rects = []
    for node in root.iter("node"):
        if node.get("package") != APP:
            continue
        rect = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        if len(rect) == 4 and rect[2] > rect[0] and rect[3] > rect[1]:
            rects.append(((node.get("scrollable") == "true", (rect[2]-rect[0])*(rect[3]-rect[1])), rect))
    if not rects:
        return None
    _, (left, top, right, bottom) = max(rects, key=lambda pair: pair[0])
    x = str((left + right) // 2)
    return (x, str(top + (bottom - top) * 7 // 10), x,
            str(top + (bottom - top) // 5), "460")


def app_control(label, stage, seconds=100):
    scrolls = 0

    def inspect(root):
        nonlocal scrolls
        if reason := known_error(root):
            raise AssertionError(stage + ":" + reason)
        target = update_control(root, label)
        if target is not None:
            return target
        if scrolls < 6 and (coords := update_view_scroll(root)) is not None:
            adb("shell", "input", "swipe", *coords)
            scrolls += 1
        return None

    return until(stage, inspect, seconds)


def span_hash(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def installed_digest():
    paths = adb("shell", "pm", "path", APP).splitlines()
    assert len(paths) == 1, "unexpected_installed_app_path_count"
    path = paths[0].removeprefix("package:")
    assert paths[0].startswith("package:") and re.fullmatch(
        r"/data/app/[A-Za-z0-9._~=/-]+/base\.apk", path
    ), "unexpected_installed_app_path"
    # Hash the actual installed bytes on Android; a 45 MB ADB copy adds
    # an unnecessary failure mode to either side of the installation.
    checksum = adb("exec-out", "sha256sum", path).split()
    assert len(checksum) == 2 and checksum[1] == path and re.fullmatch(
        r"[0-9a-f]{64}", checksum[0]
    ), "installed_app_digest_unavailable"
    return checksum[0]


def installer_diagnostic_categories(logs, dump):
    # Raw dumps stay inside the disposable emulator process. Return only
    # status IDs and fixed categories; never print intents, callers or paths.
    allow = set(re.findall(r"\bINSTALL_FAILED_[A-Z_]{1,60}\b|\bstatus=-?[0-9]{1,3}\b", logs))
    lines = logs.splitlines()
    if any((APP.lower() in line.lower() or "NoraInstallResultActivity" in line)
           and any(marker in line.lower() for marker in (
               "background activity start denied", "background activity launch blocked",
               "abort background activity starts", "bal_block", "background launch is not allowed",
           )) for line in lines):
        allow.add("nora_callback_background_launch_block")
    for section in re.split(r"(?m)^\s*(?:Session|sessionId=)", dump):
        if not re.search(r"installerPackageName[=:]\s*" + re.escape(APP) + r"(?=\s|$|,|})", section):
            continue
        allow.add("nora_packageinstaller_session_present")
        if re.search(r"(?:committed|mCommitted)[=:]\s*true", section, re.I):
            allow.add("nora_packageinstaller_session_committed")
        if re.search(r"(?:sealed|mSealed)[=:]\s*true", section, re.I):
            allow.add("nora_packageinstaller_session_sealed")
    return " ".join(sorted(allow))


def safe_installer_diagnostic():
    def optional(*command):
        try:
            return adb(*command)
        except AssertionError:
            return ""
    logs = optional("shell", "logcat", "-d", "-s", "NoraProxyInstall:E", "PackageInstaller:V",
                    "PackageInstallerSession:V", "ActivityTaskManager:V")
    dump = optional("shell", "dumpsys", "package", "installs")
    return installer_diagnostic_categories(logs, dump)


def settings_target(root):
    # Compose exposes either the Persian Text or merged row semantics.
    for node in root.iter("node"):
        if node.get("package") != APP or node.get("enabled") == "false":
            continue
        for attribute in ("text", "content-desc"):
            label = " ".join(node.get(attribute, "").strip().split())
            if label == "تنظیمات" or label.startswith(("تنظیمات, ", "تنظیمات، ")):
                return node
    return None


def first_run_action(root):
    # PermissionController's label is not sufficient by itself. Only decline
    # the explicit Android notifications request; never grant permissions for
    # update, accessibility, network, location or unrelated services.
    for package in INSTALLERS - {"com.android.packageinstaller", "com.google.android.packageinstaller"}:
        notification_prompt = any(
            node.get("package") == package and ("notification" in node.get("text", "").lower() or
                                               "اعلان" in node.get("text", ""))
            for node in root.iter("node"))
        if notification_prompt:
            identities = {name + ":id/permission_deny_button" for name in (
                "com.android.permissioncontroller", "com.google.android.permissioncontroller"
            )}
            for node in root.iter("node"):
                if node.get("package") == package and node.get("resource-id") in identities:
                    return node
    for node in root.iter("node"):
        if node.get("package") == APP and node.get("text") in (
            "بدون ارسال ادامه بده", "متوجه شدم", "بستن"
        ) and node.get("enabled") != "false":
            return node
    return None


def startup_landmarks(root):
    nodes = tuple(root.iter("node"))
    app = [n for n in nodes if n.get("package") == APP]
    labels = [n.get("text", "") or n.get("content-desc", "") for n in app]
    return ",".join(key for key, present in (
        ("app_visible", bool(app)),
        ("system_permission", any(n.get("package") in INSTALLERS for n in nodes)),
        ("launcher", any(n.get("package") in {"com.google.android.apps.nexuslauncher", "com.android.launcher3"} for n in nodes)),
        ("home", any("افزودن اشتراک" in label for label in labels)),
        ("settings_label", any("تنظیمات" in label for label in labels)),
        ("report_modal", any("بدون ارسال" in label for label in labels)),
        ("changes_modal", any("متوجه شدم" in label for label in labels)),
    ) if present) or "none"


def beta_switch_ui(root):
    title = "دریافت نسخه‌های آزمایشی (بتا)"

    def normalize(text):
        return " ".join(text.replace("\u200c", "").split())

    matches = []
    for node in root.iter("node"):
        if node.get("package") != APP or node.get("enabled") != "true":
            continue
        if not any(normalize(title) in normalize(node.get(key, ""))
                   for key in ("text", "content-desc")):
            continue
        rect = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        if len(rect) == 4 and rect[2] > rect[0] and rect[3] > rect[1]:
            matches.append(((node.get("checkable") == "true",
                             node.get("clickable") == "true",
                             (rect[2] - rect[0]) * (rect[3] - rect[1])), node))
    return max(matches, default=(None, None), key=lambda pair: pair[0])[1]


def beta_checked_state(root):
    row = beta_switch_ui(root)
    if row is None:
        return None
    parents = {child: parent for parent in root.iter() for child in parent}
    def values(node):
        return {n.get("checked") for n in node.iter("node")
                if n.get("package") == APP and n.get("enabled") == "true"
                and n.get("checkable") == "true" and n.get("checked") in ("true", "false")
                and (n is row or n.get("class") == "android.widget.Switch")}
    observed = values(row)
    if not observed:
        # Some Compose releases expose the label and switch as siblings.
        # Only accept a real switch overlapping this label's vertical bounds.
        bounds = tuple(map(int, re.findall(r"\d+", row.get("bounds", ""))))
        parent = parents.get(row)
        if parent is not None and len(bounds) == 4:
            for n in parent.iter("node"):
                if n.get("package") != APP or n.get("class") != "android.widget.Switch" or n.get("checkable") != "true" or n.get("enabled") != "true":
                    continue
                rect = tuple(map(int, re.findall(r"\d+", n.get("bounds", ""))))
                if len(rect) == 4 and max(rect[1], bounds[1]) < min(rect[3], bounds[3]) and n.get("checked") in ("true", "false"):
                    observed.add(n.get("checked"))
    # New production updater renders the actual selected channel in this
    # row. It is valid user-visible evidence even when Compose merges Switch
    # semantics. Never accept a summary elsewhere or a conflict with a Switch.
    def bounds(n):
        rect = tuple(map(int, re.findall(r"\d+", n.get("bounds", ""))))
        return rect if len(rect) == 4 and rect[2] > rect[0] and rect[3] > rect[1] else None

    # In the actual Compose row the title and status are adjacent Text
    # children. A split accessibility tree can expose them as siblings.
    # Restrict that evidence to the same immediate, compact clickable row.
    scope = row
    parent = parents.get(row)
    title_rect = bounds(row)
    parent_rect = bounds(parent) if parent is not None else None
    if (parent is not None and parent.get("package") == APP
            and parent.get("enabled") == "true" and parent.get("clickable") == "true"
            and title_rect and parent_rect and parent_rect[3] - parent_rect[1] <= 4 * (title_rect[3] - title_rect[1])
            and parent_rect[0] <= title_rect[0] <= title_rect[2] <= parent_rect[2]
            and parent_rect[1] <= title_rect[1] <= title_rect[3] <= parent_rect[3]):
        scope = parent

    def normalized(label):
        return " ".join(label.replace("\u200c", "").split())

    for n in scope.iter("node"):
        if n.get("package") != APP:
            continue
        if scope is not row and n is not row and n is not scope:
            rect = bounds(n)
            if not rect or not (parent_rect[0] <= rect[0] <= rect[2] <= parent_rect[2]
                                and parent_rect[1] <= rect[1] <= rect[3] <= parent_rect[3]):
                continue
        for label in (n.get("text", ""), n.get("content-desc", "")):
            if normalized("دریافت بتا روشن است؛ نصب با تأیید شما.") in normalized(label):
                observed.add("true")
            if normalized("دریافت بتا خاموش است؛ فقط نسخهٔ پایدار.") in normalized(label):
                observed.add("false")
    return next(iter(observed)) == "true" if len(observed) == 1 else None


def switch_diagnostics(root):
    # No raw UI text; only fixed accessibility attribute categories.
    row = beta_switch_ui(root)
    parents = {child: parent for parent in root.iter() for child in parent}
    summaries = []
    for n in root.iter("node"):
        if n.get("package") != APP:
            continue
        labels = " ".join(n.get(key, "") for key in ("text", "content-desc"))
        marker = "title" if n is row else (
            "summary_on" if "دریافت بتا روشن است" in labels else
            "summary_off" if "دریافت بتا خاموش است" in labels else
            "switch" if n.get("class") == "android.widget.Switch" or n.get("checkable") == "true" else None)
        if marker is None:
            continue
        def flag(node, key):
            return node.get(key) if node is not None and node.get(key) in ("true", "false") else "missing"
        def rect(node):
            raw = node.get("bounds", "") if node is not None else ""
            return raw if re.fullmatch(r"\[\d+,\d+\]\[\d+,\d+\]", raw) else "missing"
        p = parents.get(n)
        summaries.append((marker, flag(n,"checkable"), flag(n,"checked"), flag(n,"enabled"), rect(n),
                          flag(p,"clickable"), rect(p), p is parents.get(row)))
    return str(summaries[:16])


def contains_exact_version(label, version):
    return re.search(r"(?<![A-Za-z0-9.])" + re.escape(version)
                     + r"(?![A-Za-z0-9.\-])", label.translate(DIGITS)) is not None


def exact_beta_offer(tree):
    return any(contains_exact_version(label, NEW) and "آزمایشی" in label
               for n in tree.iter("node") if n.get("package") == APP
               for label in (n.get("text", ""), n.get("content-desc", "")))


def exact_stable_offer(tree):
    return any(contains_exact_version(label, NEW) and "نسخهٔ جدید نورا منتشر شد" in label
               and "آزمایشی" not in label
               for n in tree.iter("node") if n.get("package") == APP
               for label in (n.get("text", ""), n.get("content-desc", "")))


def await_exact_stable():
    observed = set()
    retried = False
    def inspect(root):
        nonlocal retried
        labels = [n.get("text", "") or n.get("content-desc", "")
                  for n in root.iter("node") if n.get("package") == APP]
        if any("نسخهٔ آزمایشی نورا منتشر شد" in label for label in labels):
            raise AssertionError("stable_channel_offered_beta")
        if beta_checked_state(root) is True:
            raise AssertionError("beta_unexpectedly_enabled")
        if exact_stable_offer(root):
            return True
        status = offered_state(root)
        observed.add(status)
        if "checking" not in status and not retried:
            control = update_control(root, "بررسی نسخهٔ جدید")
            if control is not None:
                retried = True
                tap(control)
        return None
    try:
        until("exact_public_stable_not_currently_offered", inspect, 135)
    except AssertionError as exc:
        capture("ota-stable-failure")
        raise AssertionError(str(exc) + ":" + "|".join(sorted(observed))) from None


def offered_state(root):
    labels = [node.get("text", "") or node.get("content-desc", "")
              for node in root.iter("node") if node.get("package") == APP]
    state = set()
    for label in labels:
        if "بررسی نسخه جدید..." in label:
            state.add("checking")
        if "نسخهٔ جدیدتری در کانال انتخاب‌شده موجود نیست" in label:
            state.add("no_matching_release")
        if "نسخهٔ جدیدتری در فهرست رسمی پشتیبان یافت نشد؛ بررسی مستقیم GitHub ناموفق بود." in label:
            state.update(("mirror", "no_matching_release"))
        if "نسخه جدید از فهرست رسمی پشتیبان آماده دانلود است." in label:
            state.add("mirror")
        if "بستهٔ هم‌نوع با نصب فعلی" in label:
            state.add("no_compatible_asset")
        if "بررسی ناموفق" in label:
            state.add("check_failed")
            for code in re.findall(r"\bHTTP ([45][0-9]{2})\b", label):
                state.add("http_" + code)
        if "نسخهٔ آزمایشی نورا منتشر شد" in label and not contains_exact_version(label, NEW):
            state.add("different_beta")
    checked = beta_checked_state(root)
    if checked is not None:
        state.add("switch_on" if checked else "switch_off")
    return ",".join(sorted(state)) or "no_known_state"


def stable_feed_confirmed(root):
    labels = [node.get("text", "") or node.get("content-desc", "")
              for node in root.iter("node") if node.get("package") == APP]
    if any("نسخهٔ آزمایشی نورا منتشر شد" in label for label in labels):
        raise AssertionError("beta_offered_before_opt_in")
    return "no_matching_release" in offered_state(root)


def await_stable_feed():
    seen = set()
    retried = False
    scrolled = False
    def inspect(root):
        nonlocal retried, scrolled
        if stable_feed_confirmed(root):
            return True
        status = offered_state(root)
        seen.add(status)
        if "check_failed" in status and not retried:
            control = update_control(root, "بررسی نسخهٔ جدید")
            if control is not None:
                retried = True
                tap(control)
        elif status == "no_known_state" and not scrolled:
            coords = update_view_scroll(root)
            if coords is not None:
                scrolled = True
                adb("shell", "input", "swipe", *coords)
        return None
    try:
        until("successful_stable_no_beta", inspect, 135)
    except AssertionError as exc:
        capture("ota-stable-failure")
        raise AssertionError(str(exc) + ":" + "|".join(sorted(seen))) from None


def pending_continue(root):
    if update_confirmation(root) is not None:
        raise AssertionError("installer_opened_before_continue")
    return update_control(root, "ادامهٔ نصب در اندروید")


def await_exact_beta():
    observed = set()
    retries = {"toggle": 0, "check": 0}

    def inspect(root):
        if exact_beta_offer(root):
            return True
        current = offered_state(root)
        observed.add(current)
        if "switch_off" in current and not retries["toggle"]:
            # Replay only an unambiguously dropped tap, never toggle off a
            # selected channel when checked state is not exposed.
            tap(beta_switch_ui(root))
            retries["toggle"] += 1
        if "check_failed" in current and not retries["check"]:
            check = update_control(root, "بررسی نسخهٔ جدید")
            if check is not None:
                tap(check)
                retries["check"] += 1
        return None

    try:
        until("exact_public_beta_not_currently_offered", inspect, 135)
    except AssertionError as exc:
        raise AssertionError(str(exc) + ":" + "|".join(sorted(observed))) from None


def current_release_notice(root, version):
    labels = [node.get("text", "") or node.get("content-desc", "")
              for node in root.iter("node") if node.get("package") == APP]
    if "تغییرات نسخهٔ جدید" not in labels:
        return None
    if any("همهٔ نسخه‌ها" in label or "جست‌وجوی نسخه یا قابلیت" in label for label in labels):
        raise AssertionError("automatic_notice_exposes_history")
    headers = [label.translate(DIGITS) for label in labels if label.startswith("نسخهٔ ")]
    if not headers:
        return None
    if headers != ["نسخهٔ " + version]:
        raise AssertionError("automatic_notice_not_exact_installed_version")
    return update_control(root, "متوجه شدم")


def release_notice_diagnostics(root, version):
    labels = [node.get("text", "") or node.get("content-desc", "")
              for node in root.iter("node") if node.get("package") == APP]
    return ",".join(key for key, present in (
        ("notice_title", any("تغییرات نسخهٔ جدید" in label for label in labels)),
        ("exact_heading", any("نسخهٔ " in label and contains_exact_version(label, version) for label in labels)),
        ("ack_text", any("متوجه شدم" in label for label in labels)),
        ("updater_page", any("نسخه و به‌روزرسانی" in label or "وضعیت نسخه" in label for label in labels)),
        ("report_dialog", any("بدون ارسال" in label for label in labels)),
        ("system_success", any(n.get("package") in INSTALLERS and
            n.get("text", "").strip().lower() in {"app installed", "app updated"} for n in root.iter("node"))),
        ("system_open", any(n.get("package") in INSTALLERS and
            n.get("text", "").strip().lower() == "open" for n in root.iter("node"))),
        ("system_done", any(n.get("package") in INSTALLERS and
            n.get("text", "").strip().lower() == "done" for n in root.iter("node"))),
    ) if present) or "none"


class PostInstallOpen:
    """An OS install may return to Launcher after am start. Retry only before
    any actual app UI was visible, never after observing a missing notice."""
    launchers = {"com.google.android.apps.nexuslauncher", "com.android.launcher3"}

    def __init__(self):
        self.visible = False
        self.retried = False

    def retry(self, root):
        packages = {n.get("package") for n in root.iter("node") if n.get("package")}
        if APP in packages:
            self.visible = True
        if self.visible or self.retried or not packages.intersection(self.launchers):
            return False
        # A foreign foreground page/installer must not be dismissed. System
        # status/navigation bars may coexist with the genuine launcher.
        if packages - self.launchers - {"com.android.systemui"}:
            return False
        self.retried = True
        return True


def await_current_release_notice():
    observed = set()
    opened = PostInstallOpen()
    def inspect(root):
        observed.add(startup_landmarks(root) + ":" + release_notice_diagnostics(root, NEW))
        if opened.retry(root):
            assert identity()[0] == NEW, "installed_version_changed"
            print("Android returned to launcher before any app UI opened; launching the newly installed app once.", flush=True)
            launch()
            return None
        control = current_release_notice(root, NEW)
        if control is not None:
            return control
        action = first_run_action(root)
        # Do not dismiss any changes dialog until the exact version is proven.
        if action is not None and action.get("text") != "متوجه شدم":
            tap(action)
        return None
    capture("ota-after-launch")
    try:
        button = until("current_release_notice", inspect, 100)
    except AssertionError:
        capture("ota-notice-timeout")
        print("First launch notice landmarks:", "|".join(sorted(observed)), flush=True)
        # Diagnostic only, never convert a failed initial launch into a pass.
        adb("shell", "am", "force-stop", APP)
        launch()
        capture("ota-notice-cold-reopen")
        root = screen_tree()
        print("Cold reopen notice landmarks:", startup_landmarks(root), release_notice_diagnostics(root, NEW), flush=True)
        raise
    capture("ota-current-version-only")
    print("Automatic post-update notice contains only the exact installed release; history is separate.", flush=True)
    tap(button)


def go_to_settings():
    deadline = time.monotonic() + 85
    seen = set()
    for _ in range(35):
        if time.monotonic() >= deadline:
            break
        root = screen_tree()
        seen.add(startup_landmarks(root))
        action = first_run_action(root)
        if action is not None:
            tap(action)
            continue
        settings = settings_target(root)
        if settings is not None:
            tap(settings)
            print("Entered Settings after first-run consent handling.", flush=True)
            return
        time.sleep(0.7)
    raise AssertionError("open_settings:timeout:" + "|".join(sorted(seen)))


def update_confirmation(root):
    controls = nodes_matching(root, INSTALLERS, {"Update", "Install", "UPDATE", "INSTALL"})
    if controls:
        return controls[0]
    # Some Android installer releases expose a generic positive-button label
    # (or localized text). Require an unmistakable actual update confirmation
    # window, AND a positive button owned by the same OS installer.
    for package in INSTALLERS:
        messages = [node.get("text", "").lower() for node in root.iter("node")
                    if node.get("package") == package]
        confirm = any(
            "want to update this app" in m or "install an update" in m for m in messages)
        if confirm:
            for node in root.iter("node"):
                if node.get("package") == package and node.get("resource-id") == "android:id/button1" \
                        and node.get("enabled") == "true":
                    return node
    return None


def source_permission_allowed():
    status = adb("shell", "cmd", "appops", "get", "--user", "0", APP, "REQUEST_INSTALL_PACKAGES")
    return re.search(r"(?m)REQUEST_INSTALL_PACKAGES:\s*allow\b", status) is not None


def handoff_landmarks(root):
    observed = []
    for package, tag in ((APP, "nora"), ("com.android.settings", "source_settings"),
                         ("com.android.packageinstaller", "aosp_installer"),
                         ("com.google.android.packageinstaller", "google_installer"),
                         ("com.android.permissioncontroller", "aosp_permission_controller"),
                         ("com.google.android.permissioncontroller", "google_permission_controller"),
                         ("com.google.android.apps.nexuslauncher", "launcher")):
        labels = [node.get("text", "") or node.get("content-desc", "") for node in root.iter("node")
                  if node.get("package") == package]
        if labels:
            observed.append(tag)
        if package == APP:
            for keyword, category in (
                ("فایل به نصب‌کننده اندروید منتقل شد", "nora_session_committed"),
                ("در حال آماده‌سازی نصب امن", "nora_staging_session"),
                ("اجازه نصب", "nora_source_permission"),
                ("APK و امضای آن تأیید شد", "nora_download_verified"),
            ):
                if any(keyword in label for label in labels):
                    observed.append(category)
    return ",".join(observed) or "none"


def await_confirmation():
    observed = set()
    seen_retry = set()
    def inspect(root):
        state = handoff_landmarks(root)
        observed.add(state)
        for transition in ("nora_staging_session", "nora_session_committed"):
            if transition in state and transition not in seen_retry:
                print("Observed second-tap installer transition:", transition, flush=True)
                seen_retry.add(transition)
        return update_confirmation(root)
    try:
        return until("android_user_confirmation", inspect)
    except AssertionError as exc:
        # Fixed category/landmark IDs only, never raw Android UI or appops output.
        raise AssertionError(str(exc) + ":" + "|".join(sorted(observed))) from None


def main(path, lane, *, baseline=None, expected=None, require_explicit_baseline_state=False, require_current_notice=False):
    if (baseline is None) != (expected is None):
        raise ValueError("incomplete_proof_identity")
    if baseline is None:
        baseline, expected = public_lane(lane)
    if lane not in ("full", "lite") or any(re.fullmatch(r"[a-f0-9]{64}", digest) is None for digest in (baseline, expected)):
        raise ValueError("invalid_proof_identity")
    assert os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
    assert adb("shell", "getprop", "ro.kernel.qemu") == "1"
    assert adb("shell", "getprop", "ro.build.version.sdk") == "35"
    assert f"package:{APP}" not in adb("shell", "pm", "list", "packages").splitlines(), "not_disposable"
    assert span_hash(path) == baseline, "wrong_baseline_bytes"
    adb("install", str(path))  # Seed only; no adb/appops/package command can install the successor.
    before = identity()
    assert before[0] == OLD and installed_digest() == baseline, "wrong_baseline_installed"
    print("Exact public baseline installed and its SHA-256 confirmed.", flush=True)
    # This disposable fixture has the same first-launch notification readiness
    # as the signed-upgrade job. Install-from-source and final update approval
    # are still driven exclusively through the live app/Android UI below.
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    launch()
    go_to_settings()
    reveal_setting("به‌روزرسانی برنامه")
    find("نسخه و به‌روزرسانی")
    print("Updater page opened; checking visible opt-in and exact release.", flush=True)
    stable_target = "-beta." not in NEW
    opt = until("opt_in_switch", beta_switch_ui)
    root = screen_tree()
    checked = beta_checked_state(root)
    if checked is not False and (checked is not None or (require_explicit_baseline_state and not stable_target)):
        capture("ota-switch-evidence")
        print("Initial switch accessibility landmarks:", switch_diagnostics(root), "state:", checked, flush=True)
        raise AssertionError("beta_on_by_default_or_not_observable")
    if stable_target:
        # A fresh signed baseline has never enabled Beta. Older stable builds
        # may not expose switch semantics. Require the exact *stable* offer,
        # never touch the toggle, reject any visible Beta or enabled switch.
        await_exact_stable()
        print("Stable feed displayed the exact public stable update without opting into Beta.", flush=True)
        capture("ota-stable-offer")
    else:
        assert not exact_beta_offer(screen_tree()), "beta_offered_before_opt_in"
        # Prove a completed network check, not an idle/default UI or an HTTP error.
        # Entry may already have launched the check; never tap a disabled control.
        root = screen_tree()
        if not stable_feed_confirmed(root) and "checking" not in offered_state(root):
            tap(app_control("بررسی نسخهٔ جدید", "stable_check"))
        await_stable_feed()
        print("Stable feed completed successfully without offering the published Beta.", flush=True)
        opt = until("opt_in_switch_after_stable_check", beta_switch_ui)
        root = screen_tree()
        checked = beta_checked_state(root)
        if checked is not False and (checked is not None or require_explicit_baseline_state):
            capture("ota-switch-evidence")
            print("Initial switch accessibility landmarks:", switch_diagnostics(root), "state:", checked, flush=True)
            raise AssertionError("beta_on_by_default_or_not_observable")
        capture("ota-opt-out")
        tap(opt)
        # Signed release preferences are intentionally not readable via run-as.
        # Observable proof is the exact prerelease appearing only after the tap.
        await_exact_beta()
        print("Explicit opt-in displayed the exact public Beta.", flush=True)
        capture("ota-opt-in")
    tap(app_control("دانلود نسخهٔ جدید", "update_download_button"))
    install = app_control("نصب به‌روزرسانی", "download_or_validation", 260)
    print("Nora downloaded and verified the exact offered release; the real Install control is ready.", flush=True)
    tap(install)
    def first_handoff(root):
        continuation = pending_continue(root)
        if continuation is not None:
            return continuation, "continue"
        sources = nodes_matching(root, {"com.android.settings"}, {"Allow from this source"})
        return (sources[0], "settings") if sources else None

    button, phase = until("continue_or_source_settings", first_handoff, 110)
    if phase == "settings":
        # Explicit source consent on this fresh, disposable emulator.
        if not source_permission_allowed():
            tap(button)
        until("install_source_permission_not_enabled", lambda _: source_permission_allowed(), 15)
        print("Android approved NoraProxy as an install source via Settings.", flush=True)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(app_control("نصب به‌روزرسانی", "retry_after_source_permission", 100))
        button = until("pending_explicit_continue", pending_continue, 110)

    # Prove the OS has not installed or opened confirmation automatically.
    assert identity() == before and installed_digest() == baseline, "installed_before_confirmation"
    print("Exact public package staged; old install identity and bytes retained before explicit Continue.", flush=True)
    # Cancel the initial unpresented request, then stage again with the same verified download.
    tap(app_control("لغو درخواست نصب", "cancel_unpresented"))
    assert identity() == before, "installed_after_cancel"
    tap(app_control("نصب به‌روزرسانی", "stage_after_cancel", 100))
    button = until("pending_explicit_continue_after_cancel", pending_continue, 110)
    assert identity() == before, "installed_before_confirmation"
    tap(button)
    button = await_confirmation()
    tap(button)  # The OS's visible final confirmation on this hosted emulator.
    print("Tapped the authenticated Android installer confirmation.", flush=True)
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        after = identity()
        if after[0] == NEW:
            assert after[1:] == before[1:], "installation_identity_changed"
            assert installed_digest() == expected, "wrong_successor_installed_bytes"
            print(f"Public {OLD} {lane} downloaded and installed exact public {NEW} through Android confirmation; original install identity retained.", flush=True)
            launch()
            if require_current_notice:
                await_current_release_notice()
            go_to_settings()
            reveal_setting("به‌روزرسانی برنامه")
            find("نسخه و به‌روزرسانی")
            until("retained_beta_switch_visible", beta_switch_ui)
            capture("ota-post-upgrade")
            root = screen_tree()
            print("Retained switch accessibility landmarks:", switch_diagnostics(root), flush=True)
            checked = beta_checked_state(root)
            assert checked is not None, "beta_opt_in_retention_not_observable"
            assert checked is (not stable_target), "selected_update_channel_not_retained"
            print("Beta remained disabled after stable upgrade." if stable_target else
                  "Beta opt-in remained enabled after update and app reopen.", flush=True)
            return
        if reason := known_error(screen_tree()):
            raise AssertionError("post_confirmation:" + reason)
        time.sleep(2)
    raise AssertionError("post_confirmation:version_did_not_change")


if __name__ == "__main__":
    try:
        import argparse
        parser = argparse.ArgumentParser(description=__doc__)
        parser.add_argument("baseline_apk", type=Path)
        parser.add_argument("lane", choices=("full", "lite"))
        parser.add_argument("--baseline-version")
        parser.add_argument("--target-version")
        parser.add_argument("--baseline-sha")
        parser.add_argument("--target-sha")
        parser.add_argument("--require-current-notice", action="store_true")
        args = parser.parse_args()
        supplied = (args.baseline_version, args.target_version, args.baseline_sha, args.target_sha)
        if any(supplied):
            if not all(supplied):
                raise ValueError("incomplete_proof_identity")
            canonical = re.compile(r"(?:0|[1-9][0-9]{0,2})(?:\.(?:0|[1-9][0-9]{0,2})){2}(?:-beta\.[1-9][0-9]{0,8})?")
            if any(not canonical.fullmatch(version) for version in supplied[:2]):
                raise ValueError("invalid_proof_version")
            if args.baseline_version == args.target_version:
                raise ValueError("target_must_differ")
            OLD, NEW = args.baseline_version, args.target_version
            main(args.baseline_apk, args.lane, baseline=args.baseline_sha, expected=args.target_sha,
                 require_explicit_baseline_state=True, require_current_notice=args.require_current_notice)
        else:
            main(args.baseline_apk, args.lane, require_current_notice=args.require_current_notice)
    except Exception as exc:
        # Keep logs suitable for unattended jobs: own fixed-stage messages and bounded OS identifiers only.
        category = str(exc) if isinstance(exc, AssertionError) else type(exc).__name__
        print(f"In-app update check stopped: {category}")
        try:
            print("Allowlisted package installer diagnostics:", safe_installer_diagnostic() or "none")
        except Exception:
            pass
        raise SystemExit(1) from None
