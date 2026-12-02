# Balance & Tunables (`Config.kt` & `EconomyConfig.kt`)

| Constant | Default | Purpose |
|---|---|---|
| `W` / `H` / `OY` / `R` / `LANE` / `TH` | 100 / 150 / 120 / 3.4 / 50 / 5 | Prototype board geometry |
| `STEP_HZ` / `MAX_STEPS_PER_FRAME` | 120 / 6 | Fixed simulation cadence |
| `SMOOTHING_TAU_SEC` | 0.035 s | Exponential orb smoothing |
| `GAP_START` / `GAP_SHRINK_PER_SCORE` / `GAP_MIN` | 22 / 0.12 / 15 | Classic gap curve |
| `SPEED_START` / `SPEED_SLOPE` / `SPEED_CAP` | 56 / 1.1 / 112 | Classic speed curve |
| `SPAWN_START_SEC` / `SPAWN_SLOPE` / `SPAWN_MIN_SEC` | 0.74 / 0.008 / 0.46 | Classic spawn cadence |
| `FIRST_SPAWN_SEC` | 0.4 s | First bar delay |
| `HIT_FORGIVENESS_R_FACTOR` | 0.35 | Edge forgiveness (`R * 0.35`) |
| `NEAR_MISS_MARGIN` | 0.9 | Near-miss window inside gap |
| `PERFECT_RATIO` | 0.18 | Center ratio for Perfect pass |
| `maxSlewUPerSec` (Classic/Hardcore/Zen) | 2.6 / 3.2 / 1.8 | Reachability fairness constraint |
| `ZONE_EVERY_PASSES` / `ZONE_BLEND_SEC` | 25 / 2.0 s | Cosmetic zone pacing |
| `DEATH_SLOWMO_SEC` / `GAMEOVER_INPUT_LOCK_MS` | 1.2 s / 350 ms | Death feedback & tap guard |
| `DAILY_RUN_COIN_CAP` | 600 | Daily soft coin limit |
