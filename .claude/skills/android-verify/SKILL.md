---
name: android-verify
description: Use after finishing any feature or before declaring a task done — runs build, tests, lint, merged-manifest network-permission check, and a security grep, then reports results.
---

# Android Verify

Run these in order. Stop at the first failure, fix it, then restart from step 1.

1. `./gradlew assembleDebug`
2. `./gradlew testDebugUnitTest`
3. `./gradlew lintDebug` — zero new errors; warnings listed in the report.
4. If a device/emulator is attached: `./gradlew connectedDebugAndroidTest`. If not, say so explicitly — do not pretend they passed.
5. Merged manifest network check:
   ```bash
   ./gradlew :app:processDebugMainManifest
   grep -rn "android.permission.INTERNET\|ACCESS_NETWORK_STATE" app/build/intermediates/merged_manifests/ || echo "OK: no network permissions"
   ```
6. Security grep (each must return nothing, or every hit must be justified):
   ```bash
   grep -rn "SHA-256\|MessageDigest" app/src/main
   grep -rnE "Log\.(d|i|v|w|e)\(.*(pin|password|dek|key)" -i app/src/main
   grep -rn "fallbackToDestructiveMigration\|allowBackup=\"true\"\|WebView" app/src/main
   grep -rn "Color(0x" app/src/main/java --include=*.kt | grep -v "/ui/theme/"
   ```
7. Report:
   ```
   Build: PASS/FAIL
   Unit tests: X passed / Y failed
   Lint: N errors, M warnings
   Instrumented: PASS/FAIL/NOT RUN (reason)
   Network permissions in merged manifest: NONE / FOUND (which dependency)
   Security grep: clean / findings
   ```
