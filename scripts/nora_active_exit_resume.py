"""Strict, test-only HOME/resume sequencing on the same live app AND daemon."""
import time

APP = "app.noraproxy/com.v2ray.ang.ui.mobile.main.MainActivity"
HOME = "com.google.android.apps.nexuslauncher/.NexusLauncherActivity"


def resume_existing(foreground, processes, home, launch, check_peer,
                    pause=lambda: time.sleep(0.7), observations=8):
    original = processes()
    assert len(original) == 2 and all(original), "missing original app or daemon process"
    assert foreground() == APP, "unexpected foreground before HOME"
    check_peer()

    def inspect():
        assert processes() == original, "app or daemon process restarted during resume"
        check_peer()
        return foreground()

    home()
    seen_home = 0
    for _ in range(observations):
        current = inspect()
        if current == HOME:
            seen_home += 1
            if seen_home == 2:
                break
        elif current in (APP, None):
            seen_home = 0
        else:
            raise AssertionError("unexpected foreground during HOME")
        pause()
    else:
        raise AssertionError("Launcher did not become the real foreground")

    # The OS can accept am start before its launcher transition has settled.
    # Retry a normal launch once only if every observed foreground was Launcher,
    # neither app nor daemon process changed, and the peer count stayed fixed.
    for attempt in range(2):
        launch()
        launcher_only = True
        for _ in range(observations):
            current = inspect()
            if current == APP:
                return
            if current is None:
                launcher_only = False
            elif current != HOME:
                raise AssertionError("unexpected foreground while resuming")
            pause()
        if not launcher_only or attempt:
            raise AssertionError("same live app did not return to foreground")
        print("Launcher stayed foreground; repeating only the normal launch once.", flush=True)
