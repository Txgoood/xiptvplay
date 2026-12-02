# Release validation: 1.0.0-rc1

Baseline: v0.9.25 / GitHub Actions build 48, commit 4e40bc0811b811f856bb886dd8e6b99b8aabe3f9.
User-reported physical tests: 21/21 passed on 2026-12-02.
This is a release candidate, not a certified final release.

Outstanding physical checks:
- Cold boot TV Box with existing accessibility permission and standby opt-in.
- Verify normal Google TV navigation before explicit LG source selection.
- Open the remote, confirm automatic connection and saved favorites.
- Test safe IP migration after a real address change, explicit pairing and user confirmation.
- Verify destination data are not overwritten; old data remain intact.
- Repeat handoff, HOME, HDMI, offline and recovery tests.

No network configuration changes are required for the cold-boot check. IP migration requires a separate controlled test. Do not transfer pairing credentials or route permission.
Build 48 reference: https://github.com/Txgoood/xiptvplay/actions/runs/46934127896/artifacts/15634807206
