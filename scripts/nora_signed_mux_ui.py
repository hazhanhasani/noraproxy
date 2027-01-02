"""Actual signed legacy Mux upgrade QA, isolated hosted emulator only.

The predecessor's real settings UI writes the old global preferences. No root,
test-only APK, storage injection, mocks, or installation reset within a lane.
The candidate must retain the real imported profile and expose correct values
or a review-required route. No VPN connection or external network is attempted.
"""
from pathlib import Path
import os
import re
import sys
import tempfile
import time

APP = "app.noraproxy"
FIXTURE_NAME = "NoraMuxFixture"
OLD_TCP = "اتصالات TCP (محدوده -1 تا 1024)"
OLD_UDP = "اتصالات XUDP (محدوده -1 تا 1024)"
NEW_TCP = "حداکثر اتصالات داخلی TCP"
NEW_UDP = "حداکثر اتصالات داخلی XUDP"
NEW_TCP_REUSE = "حداکثر استفاده مجدد TCP"
NEW_UDP_REUSE = "حداکثر استفاده مجدد XUDP"
REVIEW = "نیازمند بازبینی تنظیمات چندگانه"
REVIEW_REASON = "هستهٔ جدید نمی‌تواند دور زدن مستقل مسیر UDP را با همان تنظیمات قبلی حفظ کند."
DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩−", "01234567890123456789-")


def numeric_text(value):
    value = value.strip().translate(DIGITS)
    return value if re.fullmatch(r"-?[0-9]+", value) else None


def title_matches(value, title):
    # Exact title, or one exact segment of merged Compose accessibility text.
    norm = lambda s: " ".join(s.split())
    return any(norm(part) == norm(title) for part in re.split(r"[,،\n]", value))


def bounds(node):
    rect = tuple(map(int, re.findall(r"\d+", node.get("bounds", ""))))
    return rect if len(rect) == 4 and rect[0] < rect[2] and rect[1] < rect[3] else None


def labels(node):
    return node.get("text", ""), node.get("content-desc", "")


def field_numeric(node):
    parts = {number for value in labels(node) for part in re.split(r"[,،\n]", value)
             if (number := numeric_text(part)) is not None}
    return next(iter(parts)) if len(parts) == 1 else None


def field_value(tree, title):
    nodes = [n for n in tree.iter("node") if n.get("package") == APP and bounds(n)]
    matches = [n for n in nodes if any(title_matches(value, title) for value in labels(n))]
    fields = []
    for field in nodes:
        if field.get("class") != "android.widget.EditText":
            continue
        left, top, right, bottom = bounds(field)
        # A floating label can be a child or a separate node inside the text
        # field's bounds. Do not select an arbitrary adjacent numeric field.
        if any(m is field or m in field.iter("node") or
               (left <= (bounds(m)[0] + bounds(m)[2]) // 2 <= right and
                top <= (bounds(m)[1] + bounds(m)[3]) // 2 <= bottom)
               for m in matches):
            fields.append(field)
    return field_numeric(fields[0]) if len(fields) == 1 else None


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def ui():
    # Keep host unit tests independent of the hosted-only ADB module.
    import nora_ui_smoke
    return nora_ui_smoke


def require_fixture_locale():
    result = ui().adb("shell", "cmd", "locale", "get-app-locales", APP, "--user", "0")
    require(result == "Locales for " + APP + " for user 0 are [fa]",
            "Android did not retain the exact Persian fixture locale")


def set_fixture_locale():
    # The custom Home and engine navigation are hardcoded Persian even when
    # Android is in English. Old Mux controls are localized resources. Set
    # the supported per-app locale on this fresh emulator through Android's
    # documented shell interface, NOT via direct preference/storage writes.
    ui().adb("shell", "cmd", "locale", "set-app-locales", APP, "--user", "0", "--locales", "fa")
    require_fixture_locale()


def diagnostic_controls(tree):
    # Log only known static labels for the disposable test, never arbitrary
    # widget text, source links, profile data or full hierarchy.
    known = ("اشتراک اتصال", "تنظیمات موتور نورا", "فعال کردن Mux",
             "Enable Mux", OLD_TCP, OLD_UDP, "TCP connections (range -1 to 1024)",
             "XUDP connections (range -1 to 1024)", FIXTURE_NAME,
             NEW_TCP, NEW_UDP, NEW_TCP_REUSE, NEW_UDP_REUSE, REVIEW, REVIEW_REASON)
    nodes = [n for n in tree.iter("node") if n.get("package") == APP and bounds(n)]
    return [title for title in known if any(title in v for n in nodes for v in labels(n))]


def scroll_until(title, click=False, exact=False):
    for attempt in range(12):
        tree = ui().screen_tree()
        nodes = [n for n in tree.iter("node") if n.get("package") == APP and bounds(n)]
        matched = [n for n in nodes if any(title_matches(label, title) if exact else title in label
                                          for label in labels(n))]
        if matched:
            if click:
                # A matching leaf may be nested inside a clickable Compose row.
                # Tapping its visible center invokes the real row action.
                node = min(matched, key=lambda n: ((bounds(n)[2] - bounds(n)[0]) *
                                                   (bounds(n)[3] - bounds(n)[1])))
                tap(node)
            return tree
        if attempt == 11:
            break
        require(nodes, "No visible application hierarchy")
        left, top, right, bottom = max((bounds(n) for n in nodes),
                                        key=lambda r: (r[2] - r[0]) * (r[3] - r[1]))
        x = str((left + right) // 2)
        ui().adb("shell", "input", "swipe", x, str(top + (bottom-top)*7//10),
                 x, str(top + (bottom-top)//5), "400")
        time.sleep(.65)
    print("Visible known controls:", diagnostic_controls(tree), flush=True)
    raise AssertionError("Missing real UI control: " + title)


def tap(node):
    left, top, right, bottom = bounds(node)
    ui().adb("shell", "input", "tap", str((left+right)//2), str((top+bottom)//2))
    time.sleep(.6)


def tab(title):
    tree = ui().screen_tree()
    candidates = [n for n in tree.iter("node") if n.get("package") == APP and bounds(n)
                  and any(title_matches(t, title) for t in labels(n))]
    require(candidates, "Navigation tab not visible: " + title)
    tap(max(candidates, key=lambda n: bounds(n)[1]))


def legacy_mux_screen():
    tab("تنظیمات")
    ui().find("ظاهر برنامه")
    ui().reveal_setting("اتصال و DNS")
    ui().find("مرکز اتصال نورا")
    ui().reveal_setting("اشتراک اتصال")
    ui().find("تنظیمات موتور نورا")
    require_fixture_locale()
    print("Old engine screen visible known controls:", diagnostic_controls(ui().screen_tree()), flush=True)


def dialog_field():
    tree = ui().screen_tree()
    fields = [n for n in tree.iter("node") if n.get("package") == APP and bounds(n)
              and n.get("class") == "android.widget.EditText"]
    require(len(fields) == 1, "Expected exactly one old settings dialog editor")
    return fields[0]


def legacy_number(title, desired, change):
    scroll_until(title, click=True)
    time.sleep(.3)
    field = dialog_field()
    if change:
        tap(field)
        ui().adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
        # No shell interpolation of real data: these are bounded synthetic
        # numeric values and the old app uses a single editor field.
        for _ in range(8):
            ui().adb("shell", "input", "keyevent", "KEYCODE_DEL")
        ui().adb("shell", "input", "text", desired)
        time.sleep(.4)
        field = dialog_field()
    require(field_numeric(field) == desired, "Legacy editor value mismatch: " + title)
    ui().find("تأیید" if change else "لغو", tap=True)


def verify_old_fixture():
    # A directly imported VLESS profile can be selected automatically, so
    # Home may show Connect instead of Choose location. Proof of readiness
    # is the exact real profile in the subscription list, not the Home CTA.
    tab("اشتراک")
    scroll_until("کانفیگ‌ها", click=True, exact=True)
    scroll_until(FIXTURE_NAME, click=True, exact=True)
    ui().find("ویرایش کانفیگ")
    ui().find("بستن", tap=True)


def open_candidate_profile():
    tab("اشتراک")
    scroll_until("کانفیگ‌ها", click=True, exact=True)
    scroll_until(FIXTURE_NAME, click=True, exact=True)
    ui().find("ویرایش کانفیگ")


def verify_mapped_field(title, value):
    tree = scroll_until(title)
    require(field_value(tree, title) == value, "Incorrect migrated editor value: " + title)


def lane(signed_dir, proof_path, scenario, apksigner):
    if os.environ.get("GITHUB_REPOSITORY") != "hazhanhasani/noraproxy" or \
       os.environ.get("RUNNER_ENVIRONMENT") != "github-hosted" or \
       os.environ.get("GITHUB_REF") != "refs/heads/test/android-043-signed-mux-migration" or \
       os.environ.get("ANDROID_SERIAL") != "emulator-5554":
        raise AssertionError("Requires dedicated hosted emulator")
    from nora_signed_current_upgrade import download_public, launch, native_abis, package_state, signer
    from nora_signed_pause_ui import share, settings_ready
    from nora_signed_upgrade_catalog import predecessor_lanes
    from nora_paused_release import read_proof, verify_proof
    version = "0.4.3-beta.1"
    verify_proof(read_proof(proof_path), "913b2e3267ff11352f7ca53f55c95934572ccf3b",
                 "53275074068", version, signed_dir)
    require(scenario in ("review-full", "mapped-lite"), "Unknown scenario")
    full = scenario == "review-full"
    release = next(x for x in predecessor_lanes(version) if x.version == "0.4.2" and x.full == full)
    candidate = signed_dir / release.candidate_name(version)
    adb = ui().adb
    require(adb("shell", "getprop", "ro.kernel.qemu") == "1", "Not an emulator")
    require("package:" + APP not in adb("shell", "pm", "list", "packages", APP).splitlines(),
            "Fixture must start with an empty emulator")
    adb("shell", "wm", "size", "1080x2520")
    adb("shell", "wm", "density", "320")
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    require(adb("shell", "settings", "get", "global", "airplane_mode_on") == "1",
            "Fixture must be offline")

    with tempfile.TemporaryDirectory(prefix="nora-old-mux-fixture-") as work:
        previous = Path(work) / release.filename
        download_public(previous, release)
        require(signer(apksigner, previous) == signer(apksigner, candidate), "APK signer changed")
        require(native_abis(previous) == release.abis == native_abis(candidate), "Unexpected ABI layout")
        require("Success" in adb("install", "--no-incremental", str(previous)), "Old install failed")
        old_version, old_code, old_first = package_state()
        require((old_version, old_code) == (release.version, release.version_code), "Wrong predecessor")
        adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
        set_fixture_locale()
        launch()
        require_fixture_locale()
        print("Exact Persian app locale confirmed on old signed package.", flush=True)
        settings_ready("افزودن اشتراک")
        # A literal test-only UUID/loopback route, never a customer's server.
        share("vless://2e1a790b-5db9-4051-9018-10b02ab9b545@127.0.0.1:43031?encryption=none&type=tcp#" + FIXTURE_NAME)
        # Do not force-stop while asynchronous import is still persisting.
        settings_ready("اشتراک")
        verify_old_fixture()
        print("Exact public predecessor imported the synthetic VLESS profile.", flush=True)
        legacy_mux_screen()
        scroll_until("فعال کردن Mux", click=True)
        desired_udp = "-1" if full else "9"
        legacy_number(OLD_TCP, "137", change=True)
        legacy_number(OLD_UDP, desired_udp, change=True)
        # Restart the OLD signed app and read the actual dialogs again. This
        # proves persistence before the candidate ever executes migration.
        launch()
        settings_ready("اشتراک")
        verify_old_fixture()
        legacy_mux_screen()
        legacy_number(OLD_TCP, "137", change=False)
        legacy_number(OLD_UDP, desired_udp, change=False)
        print("Exact public predecessor persisted old global TCP=137 and XUDP=" + desired_udp, flush=True)
        adb("shell", "am", "force-stop", APP)
        require("Success" in adb("install", "--no-incremental", "-r", str(candidate)), "In-place upgrade failed")
        new_version, new_code, new_first = package_state()
        require(new_version == version and new_code == 4000269 and new_code > old_code and
                new_first == old_first, "Upgrade changed package install identity")
        launch()
        require_fixture_locale()
        settings_ready("اشتراک")
        open_candidate_profile()
        if full:
            ui().find(REVIEW)
            ui().find(REVIEW_REASON)
        else:
            require(not any(REVIEW in value for value, _ in ui().screen()),
                    "Compatible old settings were incorrectly marked review-required")
        ui().find("ویرایش کانفیگ", tap=True)
        if full:
            scroll_until(REVIEW)
            scroll_until(REVIEW_REASON)
            scroll_until("تنظیمات چندگانه را بررسی و تأیید کردم")
        else:
            verify_mapped_field(NEW_TCP, "137")
            verify_mapped_field(NEW_TCP_REUSE, "1024")
            verify_mapped_field(NEW_UDP, "9")
            verify_mapped_field(NEW_UDP_REUSE, "1024")
        # Restart and reopen the same genuine profile, checking migration is
        # durable and the review reason/positive values have survived.
        launch()
        require_fixture_locale()
        settings_ready("اشتراک")
        open_candidate_profile()
        if full:
            ui().find(REVIEW_REASON)
        else:
            ui().find("ویرایش کانفیگ", tap=True)
            verify_mapped_field(NEW_TCP, "137")
            verify_mapped_field(NEW_UDP, "9")
        require(adb("shell", "settings", "get", "global", "airplane_mode_on") == "1",
                "Fixture unexpectedly left airplane mode")
        print("Signed in-place legacy Mux migration verified: " + scenario, flush=True)


if __name__ == "__main__":
    try:
        lane(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3], sys.argv[4])
    except Exception as exc:
        # Files and screen text in the disposable fixture are synthetic, but
        # only known assertion text is required for diagnosis.
        print(str(exc) if isinstance(exc, AssertionError) else type(exc).__name__)
        raise SystemExit(1) from None
