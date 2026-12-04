# A52 hardware control center — initial source checkpoint (2026-12-03)

Base: Android Satellite cleanup branch at 603baacaba492aa1fb79bbf45d8e1c48567f710b. One existing APK, existing dashboard style and BLE/AI paths preserved. New non-exported HardwareCenterActivity prepares bounded v1 request previews for P4, Pi, Flipper, WROOM32, Uno and Termux. No network or USB operations, new permissions, fake online status, commands or GPIO writes. No radio scanner.

Hardware target: Waveshare ESP32-P4-Module-DEV-KIT Basic Kit (base SKU 30560), ESP32-P4+C6, 16 MB flash / 32 MB PSRAM; owner diagnostic report detected P4 v3.2 and COM4. C6 link and full flash backup unverified. Not Nano/C5. Existing shared protocol draft (Integration-Testing PR 464) has stale hardware identity and must be corrected before device deployment. Its version-1 envelope is reused only for a restricted read-only request subset. No direct mapping to AI1 BLE.

Next: authenticated transport and correlated bounded responses; Pi relay and P4 bring-up; capability-based live telemetry, audio allowlist, GPIO/motor safety and confirmation, storage, approved scripts, USB-C, fullscreen A52 UI. Firmware flashing stays owner-approved and local on the Acer; no automatic phone flash. No raw shell, arbitrary filesystem paths, or radio scanner.

Local JVM smoke test (from repository root, using JDK):
```
javac -d /tmp/p4-bridge-test android_satellite/app/src/main/java/com/flipperai/satellite/HardwareBridgeRequest.java android_satellite/tests/HardwareBridgeRequestTest.java
java -cp /tmp/p4-bridge-test com.flipperai.satellite.HardwareBridgeRequestTest
```

Tests authored, not executed; Android build and device testing not performed. Do not open a PR or run metered CI until owner approval, since existing PR triggers can launch multiple builds. No APK or firmware release.
