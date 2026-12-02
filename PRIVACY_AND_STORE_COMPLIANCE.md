# Privacy & Play Policy Compliance Drafts (Template — Review Before Publishing)

> **Notice**: This document is an engineering template and should be reviewed by a qualified person before store publication.

## 1. Privacy Policy Summary (`PRIVACY_POLICY.md`)
- **Developer**: `[YOUR STUDIO / DEVELOPER NAME]` · Contact: `[SUPPORT_EMAIL]`
- **Local Data**: Scores, unlocked cosmetics, settings, and ghost logs are stored locally on your device via Room & DataStore. You can erase all local data anytime in **Settings -> Reset Local Progress**.
- **Third-Party SDKs (when enabled for release)**:
  - **Google AdMob & UMP**: Device identifiers / Advertising ID and ad interaction signals, consent-gated.
  - **Google Play Billing**: Purchase tokens and entitlements handled by Google Play.
  - **Google Play Games Services**: Optional player ID, leaderboard scores, and achievements when signed in.

## 2. Data Safety Draft Answers (`DATA_SAFETY_ANSWERS.md`)
- **Offline v1.0 default (fakes active)**: Collects or shares user data? **No** (all storage on-device).
- **With AdMob + Play Games + Billing enabled**:
  - App activity / App interactions / Device or other IDs: Collected by AdMob/Play Games (VERIFY exact AdMob SDK Data Safety disclosures in Play Console).
  - Purchase history: Collected by Google Play Billing.
  - Data deletion: Users can reset local progress in-app; Play Games / AdMob data follows Google account controls.

## 3. Content Rating & Target Audience (`CONTENT_RATING_NOTES.md` / `ADS_AND_FAMILIES_NOTE.md`)
- Target audience: **Ages 13+** (not child-directed; avoids Families Policy personalisation restrictions while respecting UMP consent).
- Violence: None. User-generated content: None. Gambling/Loot boxes: None. Expected rating: **Everyone**.

## 4. Permissions (`PERMISSIONS.md`)
- `INTERNET`, `ACCESS_NETWORK_STATE`: Required only when optional AdMob / Play Games / Billing are enabled.
- `VIBRATE`: Tactile gameplay feedback (user-toggleable).
- `POST_NOTIFICATIONS`: Optional runtime permission requested only if user opts into Daily Challenge reminders.
- Zero access to location, camera, microphone, contacts, or broad storage (`FileProvider` cache only for share sheets).

## 5. Store Listing Draft (`STORE_LISTING.md`)
- **Title (<=30 chars)**: `Twin`
- **Short Description (<=80 chars)**: `One finger, two mirrored orbs. Slip through both lanes in this fast arcade.`
- **Category**: Arcade · **Tags**: casual, one-handed, reflex
- **Release Notes (v1.0.0)**: Initial release featuring Classic, Daily Challenge, Zen, Hardcore, Practice Seed sharing, Sync streaks, 5 Zones, Ghost runs, Missions, Twin Trail, and full colour-blind & reduced-motion accessibility.
