# Workflow Rules for Claude

1. **Plan before code** for any task touching more than 2 files or anything in `core/crypto` / `core/security`: state the plan, list files to create/change, wait for approval.
2. **Small, verifiable steps.** One feature per change. After each change run, in order: `assembleDebug` → `testDebugUnitTest` → `lintDebug`. Fix failures before moving on. Never claim something works without running the build.
3. **Tests are part of done:**
   - `EntryValidator`: unit tests for every rule and edge case.
   - Crypto: instrumented tests — DEK wrap/unwrap round-trip, wrong PIN fails with tag error, IV uniqueness, biometric key invalidation handling (simulate by deleting key).
   - Repository: instrumented test with an in-memory SQLCipher DB.
   - ViewModels: unit tests with fake repository.
4. **Manifest check after adding any dependency:** build, open the merged manifest, confirm no `INTERNET` / network permission. Report the result.
5. **Never** weaken a rule in `security.md` to make a build/test pass. If stuck, stop and explain.
6. **Don't expand scope.** If you think a feature is missing (search, generator, backup), suggest it in one line at the end — do not build it.
7. Commit messages: Conventional Commits (`feat:`, `fix:`, `test:`, `refactor:`, `chore:`), one logical change per commit.
8. When done with a task, report: what changed, files touched, test results, anything left undone. No fluff.
9. **Every feature or fix bumps the version** in `app/build.gradle.kts`: `versionName` patch +0.0.1 (e.g. `0.1.0` → `0.1.1`) and `versionCode` +1, in the same change. Android refuses to install an update whose `versionCode` is not higher, so both must move together. Docs-only, test-only and CI-only changes do not bump.
