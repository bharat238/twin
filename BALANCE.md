# Balance & Tunables (`Config.kt`, `GameRules.kt` & `EconomyConfig.kt`)

| Constant | Value | Purpose |
|---|---|---|
| `W` / `H` / `OY` / `R` / `LANE` / `TH` | `100 / 150 / 120 / 3.4 / 50 / 5` | Portrait board geometry |
| `STEP_HZ` / `MAX_STEPS_PER_FRAME` | `120 / 6` | Fixed simulation cadence |
| `SMOOTHING_TAU_SEC` | `0.035 s` | Exponential orb smoothing |
| `GAP_START` / `GAP_SHRINK_PER_SCORE` / `GAP_MIN` | `22 / 0.06 / 12.5` | Gap curve (floor reached at score 159) |
| `SPEED_START` / `SPEED_SLOPE` / `SPEED_CAP` | `56 / 0.60 / 150` | Speed curve up to score 150 |
| `SPEED_LATE_CAP` / `SPAWN_LATE_MIN_SEC` | `165 / 0.34 s` | Endless ramp above score 150 (150 -> 250) |
| `SPAWN_START_SEC` / `SPAWN_SLOPE` / `SPAWN_MIN_SEC` | `0.74 / 0.0025 / 0.38` | Spawn interval curve up to score 150 |
| `FIRST_SPAWN_SEC` | `0.4 s` | First bar delay |
| `HIT_FORGIVENESS_R_FACTOR` | `0.35` | Edge forgiveness (`R * 0.35`) |
| `NEAR_MISS_MARGIN` / `PERFECT_RATIO` | `0.9 / 0.18` | Close pass & center Sync thresholds |
| `maxSlewUPerSec` | `2.6` | Reachability fairness constraint (`FairnessGenerator`) |
| `ZONE_EVERY_PASSES` / `ZONE_BLEND_SEC` | `25 / 2.0 s` | Cosmetic zone pacing (Dawn/Dusk/Neon/Void/Prism) |
| `DEATH_SLOWMO_SEC` / `GAMEOVER_INPUT_LOCK_MS` | `1.2 s / 350 ms` | Death slow-mo + tap guard |
| `ComputeCoins.coinsForRun` | `score + (score^2)/120 + (25 if newBest && >=10)` | Automatic quadratic coin credit on run end |

## Deterministic Bot Verification (`BalanceBotTest`, 100 seeds = `7919 * k`)
- **FAIR** (`1.0 * maxSlewUPerSec`, `0 s` reaction delay):
  - `deaths = 0 / 100` before `120 s` (`minScore120s = 247`)
- **HUMAN** (`0.75 * maxSlewUPerSec`, `0.20 s` reaction delay):
  - `died = 100 / 100` before `240 s`
  - Death score distribution: `p10 = 90`, `median = 105`, `p90 = 119` (median inside `70..140`, `p90 < 200`)
