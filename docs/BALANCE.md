# Twin Difficulty & Economy Balance (`V1`)

> **Important Note on Measurements:** All score distributions below come from deterministic JVM simulations running the real `com.example.twin.engine.Engine` with slew-limited, reaction-delayed bots (`BalanceBotTest`). They represent a **mathematical model of automated & bounded-reaction play, NOT real human player telemetry**. Real retention and human score curves should be calibrated after 60–90 days of live telemetry.

---

## 1. Difficulty Curves & Overdrive Ramp

### Classic Curve (`score <= 250` — Unchanged)
- **Gap width (`classicGapWidth`):** Linearly narrows from `22.0` at score `0` down to a `12.5` floor (reached at score `158`..`250`).
- **Bar speed (`classicSpeed`):** Ramps across four piecewise-linear segments from `56.0` (score `0`) up to `165.0` (score `250`).
- **Spawn interval (`classicSpawnIntervalSec`):** Shortens from `0.74s` (score `0`) down to `0.34s` (score `250`).
- **Fairness & Slew (`FairnessGenerator`):** `maxSlewUPerSec = 2.6` remains untouched at all scores. Consecutive bar gaps are always reachable within physical orb slew constraints; we never generate impossible patterns.

### Overdrive Ramp (`score 250..1000`)
To prevent unlimited scores from simple automation while keeping `0..250` identical:
- `t = ((score - 250) / 750.0).coerceIn(0.0, 1.0)`
- `gap = 12.5 - (12.5 - 10.5) * t` (smoothly tapers from `12.5` to `10.5`; `toleranceU(10.5) > 0.08`)
- `speed = 165.0 + (200.0 - 165.0) * t` (smoothly climbs from `165.0` to `200.0`; `1.67` world units/tick at `120 Hz`, well below the `11.8`-unit hit band)
- `spawnInterval = 0.34 - (0.34 - 0.28) * t` (tightens from `0.34s` to `0.28s`)
- In-run calm milestone callouts fire once at:
  - `250`: **OVERDRIVE**
  - `500`: **HYPER**
  - `750`: **MASTER RUN**

### Hard Mastery Cap (`SCORE_CAP = 1000`)
- When `score` reaches `1000`, the run immediately ends in `Phase.DEAD` with `EndReason.MASTERED`:
  - No crash slow-motion or Continue option.
  - Game Over displays **"MASTER - you cleared Twin"** along with the run time (`Time Xm XXs`).
  - Leaderboard ties at `1000` break by shortest `bestDurationMs`, then earliest `bestAtMs` (Firestore) or Play Games earliest-achieved timestamp.
  - All inputs, Room queries/writes, `DataStore` reads/writes, `RunSummary`, and `firestore.rules` enforce `0..1000`.

---

## 2. Simulated Bot Model vs. Real Engine

| Bot Profile (100 seeds each, max 1500 s) | Legacy Flat Engine (>250) | V1 Overdrive + Mastery Cap |
|---|---|---|
| **Perfect input, no delay** (`1.0x` slew, 0 frames delay) | `0/100` died, reached `4,286` pts | `100/100` died/ended (`BalanceBotTest` target), median `~627`, p10 `~489`, p90 `~772`, max `<= 1000` |
| **Near-perfect** (`0.90x` slew, 3 frames delay) | Not measured | Median `~192`, p90 `~229` |
| **Elite human-like** (`0.85x` slew, 8 frames delay, noise) | Not measured | Median `~136`, p90 `~150` |
| **Good human-like** (`0.75x` slew, 12 frames delay) | Median `~105`, p10 `~90`, p90 `~119` | **Identical** (`ramp` starts strictly above `250`) |

---

## 3. Economy & Overflow Protection (`EconomyConfig`)

- **Orb skins:** 10 skins, unlock costs ranging from `150` to `5,000` coins (`15,950` total).
- **Coin curve (`ComputeCoins.coinsForRun`):** `min(9_500, clampedScore + (clampedScore^2) / 120 + newBestBonus)`:
  - Score `100`: `183` coins (`+25` if new best)
  - Score `1000` (Mastery): `9,333` coins (`+25` if new best), capped safely at `MAX_COINS_PER_RUN = 9,500`.
- **Safe arithmetic:** `ComputeCoins` evaluates in `Long`, clamps inputs to `0..SCORE_CAP`, and uses saturating `Long`/`Int` additions (`TwinRepositoryImpl`) so tampered or huge inputs cannot wrap negative.
