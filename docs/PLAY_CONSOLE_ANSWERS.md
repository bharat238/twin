# Google Play Console Questionnaire Answers — Twin

Use this reference when filling out **Policy -> App content** and **Store settings** in Google Play Console.

| Play Console Section | Answer to Select | Notes / Rationale |
|---|---|---|
| **Privacy Policy** | Live `https://...` URL hosting `docs/PRIVACY_POLICY.md` | Must match `TWIN_PRIVACY_POLICY_URL` in `gradle.properties`. Never link a raw `github.com` blob page or broken link; use GitHub Pages, Cloudflare Pages, or your own domain. |
| **App Access** | **All functionality is available without special access** | Gameplay, skins, settings, and store work immediately with no developer login wall. Optional Google Play Games sign-in uses standard Google accounts. |
| **Ads** | **Yes, my app contains ads** | Banner, interstitial, and rewarded ads via Google AdMob (removable via `ad_free_monthly` / `ad_free_lifetime`). |
| **Content Rating (IARC)** | Game -> **Arcade / Action** -> Answer **No** to violence, blood, sexual content, profanity, gambling, controlled substances, and user-generated chat/sharing; Answer **Yes** to digital purchases and advertising | Expected rating: **Everyone** / **PEGI 3** / **USK 0** (or equivalent general rating). |
| **Target Audience and Content (`D1`)** | Select **13–15**, **16–17**, **18+** ONLY. **Do NOT select Under 5, 6–8, or 9–12.** | **"Appeal to children?" -> No.** Twin uses geometric minimal arcade art, `Settings -> About` + `Privacy Policy` state `"Twin is for players aged 13 and over."`, and `AdRequestConfigFactory` sets `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE`. |
| **News Apps** | **No** | Twin is an arcade game, not a news publisher. |
| **COVID-19 Contact Tracing / Status** | **No** | Not applicable. |
| **Data Safety** | See `docs/DATA_SAFETY_ANSWERS.md` | Must accurately declare AdMob `AD_ID` / IP-region / interactions, Play Billing purchase history, and optional Play Games scores. |
| **Advertising ID (`AD_ID`)** | **Yes** -> Purposes: **Advertising or marketing**, **Analytics**, **Fraud prevention, security, and compliance** | Declared in `AndroidManifest.xml`; used by Google AdMob unless user is Ad-Free / UMP restricted. |
| **Government Apps** | **No** | Independent developer release. |
| **Financial Features** | **No** (no banking, loans, crypto, or real-money cash-out) | Twin coins are purely non-transferable in-game cosmetic tokens with zero monetary value. |
| **Health Apps** | **No** | Not a health/medical app. |
| **App Category & Tags** | **Game -> Arcade** | Up to 5 tags in Play Console (e.g., `Arcade`, `Minimalist`, `Single player`, `Offline`, `Casual`). |
