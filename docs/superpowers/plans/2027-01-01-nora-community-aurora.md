# Nora community aurora implementation plan

**Goal:** Build approved design 2 as a real voluntary native invitation. **Spec:** `docs/superpowers/specs/2027-01-01-nora-community-aurora-design.md`.

**Architecture:** Add a self-contained Compose Dialog to existing settings; offline WebP hero, native text and controls; launch only fixed official HTTPS URI on explicit CTA. No new permission, network poll, or dependency.

- [ ] Add failing packaging/navigation contracts and actual Android smoke for open, defer, close and reopen. Snapshot actual UI. No external URL navigation in offline smoke.
- [ ] Add bounded text-free WebP drawable; stage via `prepare_native_vpn.py`. Add `NoraCommunityInvite` to native overlay with responsive scroll, accessible close/defer, system-scale entry animation and explicit URL action.
- [ ] Add manual settings row and suppress release-notes overlap; preserve all existing settings, VPN and refresh state.
- [ ] Run Python suite, overlay preparation, lint and hosted Android native build+emulator; inspect screenshot before beta promotion. Reconcile concurrent location branch without overwriting it.
