# Protected public Combined Preview upgrade (disabled by default)

This staging path does not change public workflows or the updater. It does not
authorize signing, launch unsigned setup automatically, or replace a runtime-only
or arbitrary previous installation.

1. On a disposable canonical Windows runner dedicated to baseline capture, use
   the official pinned script/check from capture runs 50656439595 and 50657028395.
   Bring only the privately reviewed evidence into your trusted build job. Do not
   obtain the manifest from an end-user installation.
2. Run `python emit_combined_public_manifest.py evidence.json 0.2.5 review-ownership.generated.hpp --pinned-canonical` in a private staging directory. This pins the complete hosted JSON SHA-256.
3. Build the staged guard from an x64 MSVC developer prompt (include the private
   header directory with `/I` and keep output outside the checkout):
   `cl /nologo /std:c++20 /EHsc /MT /W4 /WX /guard:cf /I <header-dir> guard.cpp /link /DYNAMICBASE /NXCOMPAT advapi32.lib bcrypt.lib ole32.lib shell32.lib uuid.lib`.
   Inspect/archive the exact binary and SHA-256 in protected evidence.
4. Only for the disposable combined Preview acceptance build, supply
   `PreviewBundle`, `DesktopSource`, the existing runtime, broker and output defines,
   `NoraCombinedVersion=0.2.5`, `NoraCombinedUpgradeGuard=<guard.exe>`, and
   `NoraCombinedUpgradeGuardSha256=<trusted digest>` to Inno Setup. Supplying no
   guard preserves the default prohibition on overwriting an existing root.
5. Verify the pinned exact public 0.2.4 combined installer in a second fresh
   Windows VM. Seed DPAPI profiles, subscriptions and settings and record what
   was installed. Close/disconnect NoraProxy. Confirm 0.2.5 installs in place
   without legacy uninstall, registration retains its AppId, and actual profile,
   subscription and settings content are readable and equal. Verify runtime files
   and versions, registration, app start and tunnel, and uninstall cleanup with
   an unrelated nonempty sentinel retained. These tests are not performed by
   this patch. Never publish this candidate based only on build or manifest tests.

Negative gates with independent fresh fixtures/snapshots: exact public 0.2.4
runtime-only install despite the shared AppId; previous app active; wrong display
name/publisher/registration/path; same/older candidate; missing/unexpected
file or directory; changed payload; hardlink or reparse point; unsafe registry or
filesystem permissions; and mismatched guard digest. Check all refusals leave
prior app/profile bytes intact. The mismatch must also fail Inno preprocessing.
Do not require broader ACLs, kill product processes, run a previous uninstaller,
or disable signer / publisher validation to pass. The guard checks processes
during preflight; it does not claim an arbitrary later launch or system-level race
can be prevented. Do not advertise rollback without testing it.

The guarded preflight adapts the independently tested Review lineage guard.
It is not covered by the older Review's integration run. The ordinary Preview
and Stable paths and automatic unsigned launch behavior are unchanged.
