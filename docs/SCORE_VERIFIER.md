# Twin Score Replay Verifier (P8 / G7)

This directory documents the **optional Kotlin/JVM server-side score verifier** that reuses Twin's existing pure-Kotlin `Engine`, `RunRecorder`, `ScorePlausibility`, `RunRecordCodec`, and `RunReplayVerifier` with zero duplicated simulation logic and zero Android dependencies.

## Why Kotlin/JVM (no extra language)
- Twin's simulation engine (`app/src/main/java/com/example/twin/engine/*.kt`) and anti-cheat models (`app/src/main/java/com/example/twin/domain/anticheat/*.kt`) are already pure Kotlin.
- Running the verifier on the JVM guarantees bit-for-bit deterministic parity with the game without maintaining a second engine port in TypeScript or Rust.

## Build & Run Standalone CLI
Requires `kotlinc` (Kotlin 2.x CLI) and Java 17+:

```bash
kotlinc \
  app/src/main/java/com/example/twin/engine/*.kt \
  app/src/main/java/com/example/twin/domain/anticheat/*.kt \
  tools/verifier/VerifierCli.kt \
  -include-runtime -d /tmp/twin-verifier.jar

java -jar /tmp/twin-verifier.jar run_record.json
# Or via stdin:
cat run_record.json | java -jar /tmp/twin-verifier.jar -
```

Optional flags:
- `--reduced-motion` — replay with `GameRules(reducedMotion = true)` (matches smoothing `k = 1.0`).
- `--tolerance N` — allow `|replayedScore - claimedScore| <= N` (default `0`).
- `--no-exact-pass-ticks` — skip exact `passTicks` array comparison.

## Input JSON Schema (`RunRecordCodec`)
```json
{
  "seed": 42,
  "rulesVersion": 1,
  "traceBase64": "gICA...",
  "passTicks": [210, 340],
  "finalScore": 2,
  "durationMs": 3200,
  "runHash": "<64 lowercase hex sha256 chars>",
  "recordedAtMs": 1767225600000
}
```

## Output JSON & Exit Codes
- Exit `0`: `{"status":"VERIFIED", ...}`
- Exit `2`: `{"status":"REJECTED","reason":"SCORE_MISMATCH", ...}`
  - Reasons: `UNSUPPORTED_RULES_VERSION`, `INTEGRITY_INVALID`, `IMPLAUSIBLE_BOUNDS`, `EMPTY_TRACE`, `SCORE_MISMATCH`, `PASS_TICKS_MISMATCH`, `DURATION_OUT_OF_RANGE`
- Exit `1`: invalid CLI arguments or malformed JSON

## Recommended Deployment (optional, owner-managed)
- Currently Twin's Firestore rules + `ScorePlausibility` protect the leaderboard with zero extra hosting cost.
- When you want authoritative server-verified rankings, wrap `RunReplayVerifier.verify(...)` in a small Kotlin/JVM HTTP worker (e.g., Cloud Run with Firebase Admin SDK) that:
  1. Accepts a submitted `RunRecord` only from authenticated users.
  2. Rejects any run returning `REJECTED`.
  3. Writes verified high scores to a server-only collection / field (for example `verifiedBest`) using the Admin SDK.

## Honest Limitations (v1)
- `RunRecorder` captures inputs at **30 Hz quantized to 8-bit (`0..255`)**, while live gameplay steps at **120 Hz with `Double` targets**. Tight gaps may differ slightly between live input and quantized replay.
- `RunRecord` v1 does not yet encode mid-run `reducedMotion` switches or the one-time post-death `Continue` invulnerability window.
- Client-side `runHash` alone cannot defeat a modified client; authoritative trust requires running this verifier server-side and pairing it with Play Integrity attestation.
