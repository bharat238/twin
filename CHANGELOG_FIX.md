# Twin Fix Changelog

## Phase 0: Baseline
- Verified baseline build and test suite (24/24 tests pass under `HOME=/home/appuser`).
- Audited `codeBits`, `isDailyScoredAttempt`, `ParityTest`, and `SimulationRulesTest`.

## Phase 1: F-01 Daily coin farm (daily bonus once per day)
- `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`: Cleared `isDailyScoredAttempt` in `restartRun()`.
- `app/src/main/java/com/example/twin/data/repo/TwinRepositoryImpl.kt`: Guarded `countsAsDailyScored` with `priorDaily?.completed != true` and propagated `effective` across `applyRunSummary`.
- `app/src/test/java/com/example/twin/data/DailyScoredOnceTest.kt`: Added Robolectric + Room tests verifying second scored daily run and daily practice pay 0 daily bonus.

## Phase 2: F-02 Ghost codec v2 + timing
- `app/src/main/java/com/example/twin/engine/GhostRecorder.kt`: Switched to `FORMAT_V2` (header `0x42` + unsigned 16-bit big-endian samples) and fixed `GhostPlayer.step()` index to `(tick / GHOST_TICK_INTERVAL).toInt() - 1`.
- `app/src/test/java/com/example/twin/engine/GhostCodecTest.kt`: Added round-trip, 90-second capacity, garbage/v1 rejection, and timing tests.

## Phase 3: F-03 7-char seed code
- `app/src/main/java/com/example/twin/engine/ModeRules.kt`: Expanded `GameMode.codeBits` to 3 bits and updated `SeedCode` to 7-character Crockford Base32 (`LENGTH = 7`) encoding full 32-bit seeds.
- `app/src/main/java/com/example/twin/ui/screens/ModesAndDailyScreens.kt`: Updated seed input limit from `take(6)` to `take(SeedCode.LENGTH)`.
- `app/src/main/res/values/strings.xml`, `ARCHITECTURE.md`, `TEST_PLAN.md`: Updated references from 6-character to 7-character codes.
- `app/src/test/java/com/example/twin/engine/SeedCodeTest.kt`, `SystemsAndDomainTest.kt`: Added comprehensive 7-char seed/mode/edge-case tests and updated existing length assertion.

## Phase 4: F-04 Save Zen mode playtime
- `app/src/main/java/com/example/twin/domain/repo/Repositories.kt`: Added `suspend fun addZenTime(deltaMs: Long): List<String>`.
- `app/src/main/java/com/example/twin/data/repo/TwinRepositoryImpl.kt`: Implemented `addZenTime` updating `zenTimeMs`, `playTimeMs`, and `zen_10min` ("Still Water").
- `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`: Added `zenSavedMs` tracking and `flushZenTime()` called at the end of `pauseGame()`.
- `app/src/test/java/com/example/twin/data/ZenTimeTest.kt`: Added Robolectric + Room tests for Zen playtime accumulation and single-unlock behavior.

## Phase 5: F-05 Continue counts once
- `app/src/main/java/com/example/twin/domain/model/Models.kt`: Added `isContinuation: Boolean = false` to `RunSummary`.
- `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`: Tracked `firstDeathSummary` and submitted only the delta on post-continue death without incrementing run counts or interstitial counters twice.
- `app/src/main/java/com/example/twin/data/repo/TwinRepositoryImpl.kt`: Avoided incrementing `lifetimeRuns` when `isContinuation == true`.
- `app/src/main/java/com/example/twin/domain/usecase/EconomyConfig.kt`: Skipped `COMPLETION_FLOOR_COINS` when `summary.isContinuation == true`.
- `app/src/test/java/com/example/twin/data/ContinueDeltaTest.kt`: Added tests for continuation delta stats and coin floor exclusion.

## Phase 6: F-06 Ghost only on same seed
- `app/src/main/java/com/example/twin/data/db/Daos.kt`: Added `getBestGhostForSeed(mode, seed)`.
- `app/src/main/java/com/example/twin/domain/repo/Repositories.kt`, `data/repo/TwinRepositoryImpl.kt`: Added `getBestGhostBlobForSeed(mode, seed)`.
- `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`: Scoped non-Daily ghost loading to `effectiveSeed` and added `retrySameSeed()`.
- `app/src/main/res/values/strings.xml`, `ui/game/GameOverlays.kt`, `ui/game/GameScreen.kt`: Added secondary "Retry This Level" button on Game Over card for seeded retries with same-seed ghost.
- `app/src/test/java/com/example/twin/data/RunDaoGhostSeedTest.kt`: Verified best non-continued ghost lookup per `(mode, seed)`.

## Phase 7: F-07 Small logic and gameplay fixes
- `app/src/main/java/com/example/twin/engine/Engine.kt`: Guarded near-miss and score/pass credit against unsafe bars while invulnerable (`7a`), added `currentTarget()` (`7e`), and documented colour-only Echo swap (`7f`).
- `app/src/main/java/com/example/twin/engine/ModeRules.kt`: Removed unused `DailyModifier.doubleCoinsAfter30` and added KDoc notes for `MIRROR_DAY` and `ECHO` (`7f`).
- `app/src/main/java/com/example/twin/data/repo/TwinRepositoryImpl.kt`: Made `starter_bundle` entitlement grant idempotent (`7c`).
- `app/src/main/java/com/example/twin/ui/game/GameViewModel.kt`: Tracked `runDayKey` at run start for midnight-crossing Daily runs (`7b`), guarded rewarded ad double-taps (`7d`), used `engine.currentTarget()` on key nudge (`7e`), and set `phase = Phase.PAUSED` on `TutorialFinished` (`7h`).
- `app/src/main/java/com/example/twin/ui/game/BoardCanvas.kt`: Added `FocusRequester` on canvas (`7e`) and throttled frame loop in `READY`/`PAUSED` phases (`7g`).
- `app/src/test/java/com/example/twin/engine/EngineInvulnTest.kt`, `data/EntitlementIdempotencyTest.kt`: Added red-then-green verification tests for `7a` and `7c`.

## Phase 8: F-08 Release and APK hygiene
- `app/build.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`: Set `isDebuggable = false`, added `androidResources { localeFilters += listOf("en") }`, moved `ui-tooling-preview` to `debugImplementation`, removed unused `google-services` plugin and unreferenced catalog aliases (`signingConfigs` preserved untouched per environment guardrails).
- `app/src/main/java/com/example/twin/ui/components/TwinComponents.kt`: Removed unused `@Preview` composable so release compilation succeeds without `ui-tooling-preview`.
- `app/proguard-rules.pro`: Kept minimal enum and `*Annotation*` ProGuard/R8 rules.
- `.gitignore`: Added `*.jks` and `*.keystore`.
- `app/src/main/res/xml/backup_rules.xml`, `data_extraction_rules.xml`: Included `datastore` directory and excluded `twin.db-journal`.
- `app/src/main/AndroidManifest.xml`: Removed unused `INTERNET` and `ACCESS_NETWORK_STATE` permissions with reminder comment.
- `app/src/main/res/xml/locales_config.xml`: Restricted declared locales to `<locale android:name="en" />`.
- `app/src/main/java/com/example/twin/platform/time/TrustedClock.kt`: Documented session-only tampering detection limitation in `nowUtcMs()` KDoc.

## Phase 9: F-09 Balance
- `app/src/main/java/com/example/twin/engine/Config.kt`: Updated `GAP_MIN` (15 -> 12.5), `GAP_SHRINK_PER_SCORE` (0.12 -> 0.06), `SPEED_CAP` (112 -> 150), `SPEED_SLOPE` (1.1 -> 0.60), `SPAWN_MIN_SEC` (0.46 -> 0.38), `SPAWN_SLOPE` (0.008 -> 0.0025).
- `app/src/main/java/com/example/twin/engine/ModeRules.kt`: Raised Hardcore speed cap (128 -> 165) and lowered spawn floor (0.40 -> 0.34).
- `app/src/test/java/com/example/twin/engine/BalanceBotTest.kt`: Added 100-seed FAIR and HUMAN deterministic bot harness (`0/100` FAIR deaths before 120 s in Classic/Hardcore; HUMAN Classic `100/100` deaths before 240 s, `p10=90, median=105, p90=119`).
- `app/src/test/java/com/example/twin/engine/ParityTest.kt`, `SimulationRulesTest.kt`: Updated golden curve assertions and speed/slew check upper bounds for the retuned curves with 1-line comments.
- `BALANCE.md`: Documented updated curve constants and bot test metrics.

## Phase 10: Final verification
- Ran clean build, full unit/Robolectric test suite, debug APK assembly, and verification greps across `app/src`.

## Phase 11: Runtime playability & touch-to-start fixes
- `app/src/main/java/com/example/twin/engine/Engine.kt`: Synced `renderSnapshot` immediately inside `start()`, `pause()`, `resume()`, and `continueAfterDeath()` so the simulation frame loop wakes and steps without stalling on a stale `READY`/`PAUSED` snapshot.
- `app/src/main/java/com/example/twin/ui/game/BoardCanvas.kt`: Replaced `delay(50)` polling with `uiState.first { ... }` wake-up during `READY`/`PAUSED` and tightened active pointer consume/release handling.
- `app/src/main/java/com/example/twin/ui/game/GameOverlays.kt`: Removed full-screen `clickable` and `verticalScroll` blockers from `ReadyOverlay` so "Drag anywhere to start" begins gameplay and steers the orbs in a single motion.
- `app/src/main/java/com/example/twin/ui/game/GameScreen.kt`, `GameViewModel.kt`: Wrapped `activity.display?.supportedModes` in `runCatching`, ran death slow-mo delay concurrently with persistence writes, populated death hint/summary immediately for slow-mo skip, guarded `onDied`/`scheduleButtonUnlock` against stale restarts, and suppressed `PauseOverlay` flash on `TutorialFinished` while showing `tutorial_done`.
- `app/src/test/java/com/example/twin/ui/TwinUiPlayabilityTest.kt`: Added end-to-end Compose + Robolectric playability verification covering Tutorial drag, Ready drag-to-start, active simulation progression, Pause/Resume countdown, Menu -> Play Classic, and deterministic Death -> Game Over -> Play Again.
