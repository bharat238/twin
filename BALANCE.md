# Balance & Tunables (`Config.kt`, `ModeRules.kt` & `EconomyConfig.kt`)

| Constant | Default | Purpose |
|---|---|---|
| `W` / `H` / `OY` / `R` / `LANE` / `TH` | 100 / 150 / 120 / 3.4 / 50 / 5 | Board geometry |
| `STEP_HZ` / `MAX_STEPS_PER_FRAME` | 120 / 6 | Fixed simulation cadence |
| `SMOOTHING_TAU_SEC` | 0.035 s | Exponential orb smoothing |
| `GAP_START` / `GAP_SHRINK_PER_SCORE` / `GAP_MIN` | 22 / 0.06 / 12.5 | Classic gap curve (reaches 12.5 at score 159) |
| `SPEED_START` / `SPEED_SLOPE` / `SPEED_CAP` | 56 / 0.60 / 150 | Classic speed curve (reaches 150 at score 157) |
| `SPAWN_START_SEC` / `SPAWN_SLOPE` / `SPAWN_MIN_SEC` | 0.74 / 0.0025 / 0.38 | Classic spawn cadence (reaches 0.38 s at score 144) |
| `Hardcore` speed cap / spawn floor | 165 / 0.34 s | Hardcore escalation limits |
| `FIRST_SPAWN_SEC` | 0.4 s | First bar delay |
| `HIT_FORGIVENESS_R_FACTOR` | 0.35 | Edge forgiveness (`R * 0.35`) |
| `NEAR_MISS_MARGIN` | 0.9 | Near-miss window inside gap |
| `PERFECT_RATIO` | 0.18 | Center ratio for Perfect pass |
| `maxSlewUPerSec` (Classic/Hardcore/Zen) | 2.6 / 3.2 / 1.8 | Reachability fairness constraint |
| `ZONE_EVERY_PASSES` / `ZONE_BLEND_SEC` | 25 / 2.0 s | Cosmetic zone pacing |
| `DEATH_SLOWMO_SEC` / `GAMEOVER_INPUT_LOCK_MS` | 1.2 s / 350 ms | Death feedback & tap guard |
| `DAILY_RUN_COIN_CAP` | 600 | Daily soft coin limit |

## Phase 9 Deterministic Bot Verification (`BalanceBotTest`, 100 seeds = `7919 * k`)
- **FAIR** (`1.0 * maxSlewUPerSec`, 0 delay):
  - Classic: `0 / 100` deaths before 120 s (min score at 120 s = `241`)
  - Hardcore: `0 / 100` deaths before 120 s (min score at 120 s = `322`)
- **HUMAN** (`0.75 * maxSlewUPerSec`, 0.20 s reaction delay in Classic):
  - Deaths before 240 s: `100 / 100`
  - Death score distribution: `p10 = 90`, `median = 105`, `p90 = 119` (vs baseline pre-retune `median = 38` due to 0.46 s spawn floor at score 35)
