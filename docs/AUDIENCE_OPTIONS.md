# Target Audience Options — Twin (D1 Locked vs. Families Comparison)

## Status: Option A (13+ General Audience) Is Implemented (`Decision D1`)
Twin targets **ages 13+ only** (ages 13–15, 16–17, and 18+ in Google Play Console). It is **not** a children's app or a Google Play Families app.

---

## Option A — 13+ General Audience (IMPLEMENTED)
- **Play Console Target Audience:** `13–15`, `16–17`, `18+` (do **not** select `Under 5`, `6–8`, or `9–12`).
- **Store Listing & Copy:** Neutral arcade phrasing; no child-directed cartoons, toys, or "kids" keywords; `Settings -> About` and `Privacy Policy` state `"Twin is for players aged 13 and over."`
- **AdMob Configuration (`AdRequestConfigFactory.build13PlusConfig`):**
  - `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE`
  - `TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE`
  - `MAX_AD_CONTENT_RATING_T`
- **UMP & AD_ID:** Standard Google UMP consent flow (EEA/UK/US states) + `com.google.android.gms.permission.AD_ID` declared.
- **Play Games Services:** Standard public leaderboard and optional Google account sign-in allowed without Families restrictions.

---

## Option B — Designed for Families / Under-13 (NOT IMPLEMENTED — Separate Project Required)
If a future developer ever decides to target users under 13 (or a mixed audience including under 13), Google Play's **Families Policy** imposes strict requirements that are **not compatible** with Twin's current codebase without a dedicated rebuild:
1. **No Personalized Ads or Advertising ID for Children:** Remove/restrict `AD_ID` transmission for child users and use only **Google Play Families Self-Certified Ads SDKs** with non-personalized ads.
2. **Ad Request Tags:** Set `TAG_FOR_CHILD_DIRECTED_TREATMENT_TRUE` and `MAX_AD_CONTENT_RATING_G` (`G`-rated ads only).
3. **Neutral Age Screen:** If targeting mixed ages (e.g., under 13 + 13+), implement a neutral age screen (month/year selector that does not encourage falsifying age) before any SDK initialization, consent, or ad request.
4. **Play Games Services Restrictions:** Public social leaderboards and display names for child accounts require verifiable parental consent / Families-compliant account handling; standard Play Games public profiles are generally disabled or restricted for supervised accounts.
5. **Strict Store & Privacy Review:** Additional Families Self-Certification questionnaire, no external browser/store links without a **parental gate**, and stricter review timelines.

> **Decision Reminder (`D1`):** Do **not** check any under-13 age group in Play Console for Twin. Keep Option A active.
