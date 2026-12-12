# Google Play Console Questionnaire Answers — Twin

Use this reference when filling out **Policy -> App content** and **Store settings** in Google Play Console.

| Play Console Section | Answer to Select | Notes / Rationale |
|---|---|---|
| **Privacy Policy** | Live `https://...` URL hosting `docs/PRIVACY_POLICY.md` | Must match `TWIN_PRIVACY_POLICY_URL` in `gradle.properties`. Never link a raw `github.com` blob page; use GitHub Pages, Cloudflare Pages, or your own domain. |
| **App Access** | **All functionality is available without special access** | Solo gameplay, skins, shop, settings, and World Ranking work immediately with no login gate. Friends, Squads, and Challenges allow optional one-tap anonymous nickname profile creation directly inside the app. |
| **Ads** | **Yes, my app contains ads** | Post-run Interstitial and opt-in Rewarded Continue ads via Google AdMob (zero banners; zero ads on Menu/Compete/Profile/Squads/Challenges; removable via `ad_free_monthly` / `ad_free_lifetime`). |
| **Content Rating (IARC)** | Game -> **Arcade / Action** -> Answer **Yes** to **Users interact / share info (nicknames & custom squad names)** and **In-app moderation / blocking / reporting**; Answer **Yes** to digital purchases and advertising; Answer **No** to violence, blood, sexual content, profanity, gambling, and controlled substances | Twin includes local profanity/character validation (`blocked_words.txt`), Report (`OFFENSIVE_NAME`, `CHEATING_SCORE`, `SPAM`), and Block player controls, keeping age suitability at **13+**. |
| **Target Audience and Content (`D1`)** | Select **13–15**, **16–17**, **18+** ONLY. **Do NOT select Under 5, 6–8, or 9–12.** | **"Appeal to children?" -> No.** Twin uses geometric minimal arcade art, `Settings -> About` + `Privacy Policy` state `"Twin is for players aged 13 and over."`, and `AdRequestConfigFactory` sets `TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE`. |
| **Account Deletion (Web URL)** | Provide a public `https://` page on your website documenting **Menu -> Profile Avatar -> Delete My Profile** | Required by Google Play when optional in-app accounts (anonymous Firebase profiles) exist. See `docs/RELEASE_CHECKLIST.md`. |
| **News Apps** | **No** | Twin is an arcade game, not a news publisher. |
| **COVID-19 Contact Tracing / Status** | **No** | Not applicable. |
| **Data Safety** | See `docs/DATA_SAFETY_ANSWERS.md` | Declare anonymous Firebase User IDs, nicknames, scores, AdMob `AD_ID` / IP-region / interactions, Play Billing purchase history, and optional Play Games scores. |
| **Advertising ID (`AD_ID`)** | **Yes** -> Purposes: **Advertising or marketing**, **Analytics**, **Fraud prevention, security, and compliance** | Declared in `AndroidManifest.xml`; used by Google AdMob unless user is Ad-Free / UMP restricted. |
| **Government / Financial / Health Apps** | **No** | Twin coins and Rival Slayer skins are strictly non-transferable in-game cosmetics with zero monetary value. |
| **App Category & Tags** | **Game -> Arcade** | Up to 5 tags in Play Console (e.g., `Arcade`, `Minimalist`, `Casual`, `Competitive`, `Score attack`). |
