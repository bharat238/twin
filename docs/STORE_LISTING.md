# Google Play Store Listing — Twin

> **Contact / Links (fill in Play Console Store Settings before submitting):**
> - **Developer Name:** `[DEVELOPER NAME]`
> - **Support Email:** `[CONTACT EMAIL]`
> - **Privacy Policy URL:** `[PRIVACY POLICY URL]` (must be live `https://` and match `TWIN_PRIVACY_POLICY_URL` in `gradle.properties`)

## Metadata
- **App Title (max 30 chars):** `Twin: Dual Orb Dodge` (20 chars)
- **Launcher Label (`app_name`):** `Twin` (4 chars)
- **Package Name:** `<TWIN_APPLICATION_ID>` *(set `TWIN_APPLICATION_ID` in `gradle.properties` **BEFORE** first Play Console upload, e.g. `com.<yourhandle>.twin`)*
- **Category:** Game — Arcade
- **Target Audience:** Ages 13+ (`13–15`, `16–17`, `18+`)
- **Content Rating:** Everyone (declare Ads + In-App Purchases + Optional Online Interaction via Play Games Leaderboard)
- **Ads Declaration:** Contains ads (`interstitial`, `rewarded`) — optional Go Ad-Free purchase removes interstitials and grants free once-per-run Continue
- **Tags / Keywords (8):** `arcade`, `reflex`, `one-handed`, `minimalist`, `dodge`, `highscore`, `endless`, `leaderboard`

## Short Description (77 / 80 chars)
`One finger, two mirrored orbs. Slip through both lanes and climb world rank.`

## Full Description (under 4000 chars)
Two worlds, one finger.

Twin is a crisp, deterministic 120 Hz mirrored arcade challenge built for instant restarts and pure thumb-reflex mastery.

Drag anywhere on the screen to steer the orange orb—its blue twin mirrors you simultaneously in the opposite lane. Line up both orbs cleanly through oncoming alternating gaps before the bar arrives.

FEATURES
- Focused Arcade Mastery: One core game tuned for deep, fair progression from your very first run to high-speed Zone transitions (Dawn, Dusk, Neon, Void, Prism).
- Global World Ranking: Compete worldwide via Google Play Games Services across All-Time, Weekly, and Today leaderboards with Around-Me rival chasing. (Optional sign-in; plays smoothly offline with local high scores.)
- Fair 120 Hz Physics & Sync Combos: Center passes build your Sync streak with rising audio pitch, near-miss callouts, and an in-board personal BEST horizon line.
- 10 Unlockable Orb Skins: Earn virtual in-game coins automatically on every run to unlock 10 visual orb palettes and trails. Coins are virtual-only inside Twin and have no real-world value.
- Accessible by Design: Supports colour-blind high-contrast mode, reduced motion, left-handed HUD mirroring, Absolute or Relative touch control, and adjustable HUD sizing.
- Ad-Supported with Optional Ad Removal: Watch an optional rewarded ad to Continue once per run, or remove interstitial ads via Monthly or Lifetime Ad-Free through Google Play Billing.

## Required Visual Assets (Play Console)
- **App Icon (`512 x 512` PNG, 32-bit, alpha optional):**
  - Export/resize the clean artwork at `app/src/main/res/drawable/twin_icon_asset_1796136814603.jpg` (adaptive launcher outputs also in `app/src/main/res/mipmap-xxxhdpi/ic_launcher.png`).
  - Do not add "NEW", "FREE", or "BEST" text overlays to the icon.
- **Feature Graphic (`1024 x 500` PNG or 24-bit JPG, no alpha):**
  - Composition brief: Left half warm paper lane (`#F7F3E9`) with orange orb (`#F25F29`), right half slate-tinted lane (`#ECEFF4`) with blue orb (`#2563EB`), crisp ink center divider (`#141821`), diagonal white/ink barrier bars subtly framing the edges, bold geometric `TWIN` wordmark centered/left, tagline `"TWO WORLDS, ONE FINGER."` beneath. Keep outer 15% safe margin free of text; no promotional claims or store badges.
- **Phone Screenshots (Play requires >= 4, 6–8 recommended, `1080 x 1920` 9:16 PNG/JPG):**
  1. **Active Gameplay (Dawn Zone):** Two mirrored orbs mid-dodge with crisp gap bars, Sync badge, and personal BEST horizon line visible.
  2. **High-Speed Zone Transition (Neon / Void):** Shows `Score 40+` Zone color shift and near-miss visual callout.
  3. **Game Over Card:** Clean summary showing score, `+Coins`, `World Rank` badge, `Continue` option, and `Play Again`.
  4. **World Ranking:** Play Games global leaderboard (`All time` / `Weekly` / `Today`, `Top 25` / `Around me`).
  5. **Orb Skins Grid:** 3-column skins grid with live animated twin preview and high-contrast / colour-blind badge.
  6. **Settings & Accessibility:** Input Mode (`Absolute`/`Relative`), Colour-Blind Palette, Reduced Motion, and HUD customization toggles.
- **Tablet Screenshots (Recommended if supporting Large Screens):**
  - Capture 2–4 clean landscape or portrait `16:9` / `4:3` screenshots (`>= 1080 px` minimum dimension) on a tablet emulator/device showing the centered card layout cleanly without banner bars.

## Store Targets to Monitor Post-Launch
- Day-1 retention > 25%
- Average >= 6 runs per session
- Interstitial show rate aligned with 2-run / 40 s / 8 s-run policy
- Crash-free sessions > 99.5% (Play Console Android vitals)
