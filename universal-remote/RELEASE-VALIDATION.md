# Release validation: 1.0.0

Baseline: v1.0.0-rc7 / build 59, commit c2033ff84c7053b444140b90f85a8aed20e13ccf.
Reference APK: https://github.com/Txgoood/xiptvplay/actions/runs/46968556522/artifacts/15653993911

## Physical validation (LG 49UF8507-ZB, webOS 2.0; Xiaomi TV Box S 4K, Android 14)
- RC4: real IP transition .19 to .39 accepted existing LG registration; user confirmed no new TV prompt.
- RC5: background .39 to .38 transition logged while Google TV launcher remained visible.
- RC6: background .38 to .36 transition logged; later intermittent socket failure and remote routing issue observed.
- RC7: automatic recovery after ConnectException; real .36 to .35 transition verified in connection settings. User reported 4/4 pass: live TV, channel keys, HOME return, no manual setup.
- 2026-12-03 local time: cold boot confirmed by uptime and boot_completed; launcher and accessibility service started without opening app. User reported 4/4 pass after cold boot: ready connection, live TV, channel change, HOME.
- Final changes limited to version, display label, artifact naming and this document. No functional changes to RC7.

## Known limitations
- IP rediscovery can take several minutes, especially when an old activity remains alive. Exact root cause of intermittent LG port unavailability is not established.
- Existing authorization must still be accepted by LG; revoked credentials/factory reset may require a new approval.
- SSDP UUID/MAC are discovery hints, not cryptographic authentication. Use on trusted home networks only.
- Accessibility service and standby opt-in must remain enabled. Active routing grants are not copied between addresses; source safety checks remain in place.
- HDMI configuration is retained for the same TV; physical HDMI cable moves may require manual verification.
- Full cold boot with simultaneous IP change, modem outage and prolonged soak tests have not been independently verified on this final binary.
- CI assembles a debug variant signed with the persistent project certificate, not a hardened store-release build. Final denotes the validated home-use baseline.
- Final APK build, signature verification and installation must be confirmed separately.
