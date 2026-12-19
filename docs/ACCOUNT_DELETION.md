# Delete Your Twin Account & Data

**App:** Twin  
**Developer:** `[DEVELOPER NAME]`  
**Support Email:** `[CONTACT EMAIL]`  
**Last Updated:** `[EFFECTIVE DATE]`

> Host this page publicly over `https://` (for example via GitHub Pages or Cloudflare Pages) and paste its URL into **Google Play Console -> App content -> Data safety -> Account deletion URL**. Fill in the bracketed placeholders with your real details before publishing.

---

## Option 1: Delete Directly Inside the App (Immediate)

Solo play in Twin does not require an account. If you created an optional **Player Profile** (via Firebase Anonymous Auth or Sign in with Google), you can delete it permanently in-app:

1. Open **Twin**.
2. From the **Menu**, tap your **Profile avatar** in the top bar.
3. Scroll down and tap **Delete My Profile**.
4. Confirm both prompts (**Delete Forever**). If you signed in with Google and Firebase asks for a recent login, confirm your Google sign-in to complete deletion.

### What is deleted immediately
- Your public player profile (`users/{uid}`: nickname, orb avatar, country flag code, friend code, scores, run metadata).
- Your notification settings & push token document (`users/{uid}/private/fcm`), if present.
- Your friend code mapping (`friendCodes/{code}`), owned friend edges (`users/{uid}/friends`), and block list (`users/{uid}/blocked`).
- Your outgoing friend requests and squad member entries.
- Your Firebase Authentication account and local run records on this device.

### What stays or must be cleared separately
- **Local game data** (best score, virtual coins, unlocked orb skins, and preferences) stays on your device. To erase it, open **Settings -> Reset Local Progress** or uninstall Twin.
- **Google Play Games Services** scores and gamertag activity are managed in your Google Account / Play Games settings.
- **Abuse reports** submitted by or about accounts are retained separately as minimal moderation records until reviewed.
- **Sign Out** (instead of Delete My Profile) clears this device's session and cached social data while keeping your cloud backup intact.

---

## Option 2: Request Deletion Help Without the App

If you no longer have access to the device where you used Twin, email **`[CONTACT EMAIL]`** with:
- Subject: `Twin Account Deletion Request`
- Your approximate **Friend Code** (e.g., `TW-XXXXXX`) or **nickname**

Because Twin does not read or store your Google email address, legal name, or phone number, manual deletion requests may require verifying your Friend Code or account details. We will respond within `[RESPONSE WINDOW, e.g. 7 days]`.
