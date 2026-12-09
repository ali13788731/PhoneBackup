# Phone Backup

**Phone Backup** is an Android application for creating and restoring local backups of contacts, call history, and SMS messages. It is developed by **Mr.PC**.

- Package name: `ir.mrpc.phonebackuppro`
- Current source version: `2.6` (versionCode `10`)
- Minimum Android version: Android 10 (API 29)
- Interface: Persian (RTL) with English fallback
- Distribution: Cafe Bazaar and direct APK download

## Main features

- Back up contacts, call history, and SMS messages.
- Restore selected backup data, including contacts, call history, and SMS.
- Create separate backups for each data category or a full backup.
- Choose items to include where supported by the selected plan.
- Browse, restore, share, and delete saved backup files.
- JSON and VCF contact export options.
- Persian interface, Jalali dates, light/dark themes, and app settings.
- Free and premium tiers; premium purchase is integrated with Cafe Bazaar.

## Simple and advanced mode

- **Simple mode**: contacts, call history and SMS. Contacts backup/restore is **free**; call-history and SMS backup/restore need the paid plan.
- **Advanced mode** (switch at the top of the Home tab): the full feature catalog (`Features.kt`), grouped by category. Paid features are dimmed on the free plan and open the purchase dialog when tapped. Every entry is labelled READY / LIMITED / SOON / IMPOSSIBLE and answers: root? special permission? ADB? manufacturer API? Google Play limit? restorable on another phone?
- **Advanced backup centre** (`AdvancedScreen.kt`, `FileScanner.kt`, `FileBackup.kt`, `Exports.kt`): deep file search (hidden folders, files without extension recognised by content), content-based duplicate detection (size, fingerprint, SHA-256), incremental + resumable file backup to a user-chosen folder (internal, SD card, USB, cloud provider), restore to original paths without overwriting, APK + app list export, device/settings/calendar/accounts export, scheduled auto backup (WorkManager).
- Not implemented on purpose / not possible: Wi-Fi passwords, browser data, private app data, passwords/keys/tokens, chat databases of other apps, Android/data. See the in-app catalog for the reason of each.

## Privacy and permissions

Phone Backup accesses contacts, call history, and SMS only for the backup and restore features selected by the user. Android permissions are requested for the relevant operations:

| Permission / access | Purpose |
|---|---|
| Read contacts | Read contacts for backup |
| Write contacts | Restore contacts |
| Read SMS | Read SMS messages for backup |
| Read call log | Read call history for backup |
| Write call log | Restore call history where Android permits |
| Default SMS role | Requested when required by Android for SMS restoration |
| Notifications | Show app notifications, where permitted |
| Cafe Bazaar billing permission | Support in-app purchases through Cafe Bazaar |

The app manifest explicitly removes the Android `INTERNET` permission. Backup data is written to files selected or managed by the user on the device. A backup file is shared outside the app only when the user explicitly chooses a sharing action and destination. Payment processing is handled through Cafe Bazaar and is subject to Cafe Bazaar's own terms and privacy practices.

Read the full [Privacy Policy](store/privacy-policy-fa.md).

## Build variants

The project defines two product flavors:

- **free** — the store build; premium features remain locked until a valid Cafe Bazaar purchase is confirmed.
- **premium** — a test build with premium features unlocked. It is for testing only and must not be distributed as the store version.

Build commands (JDK 17):

```bash
gradle :app:assembleFreeDebug
gradle :app:assembleFreeRelease
gradle :app:assemblePremiumDebug
```

The `freeRelease` task requires the Cafe Bazaar RSA key. For a signed release, configure the signing secrets described below.

## GitHub Actions release build

The workflow at `.github/workflows/build.yml` builds the signed `freeRelease` APK and publishes it as a GitHub Release when code is pushed to `main`.

Configure these repository Actions secrets before running the workflow:

- `KEYSTORE_BASE64` — Base64-encoded release keystore
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`
- `BAZAAR_RSA_KEY` — Cafe Bazaar RSA public key

Keep the release keystore and its passwords backed up securely. Do not commit them to the repository. The release workflow must use the same signing key as previous store releases so Android can install updates over the existing app.

The workflow attaches the APK and a SHA-256 checksum file to the GitHub Release. After the run succeeds, download the APK from the repository's **Releases** page.

## Before publishing

1. Verify the app's package name and version in `app/build.gradle.kts`.
2. Test backup and restore of each supported data type on a real device.
3. Test the Cafe Bazaar purchase flow with the correct product ID and RSA key.
4. Review the [Privacy Policy](store/privacy-policy-fa.md) and make sure it accurately describes the released build.
5. Upload the exact release APK to VirusTotal if a SHA-256 hash is needed for a Play Protect appeal. Use the hash of that APK, not the source ZIP or repository archive.

## Important notes

- Android may require the app to become the default SMS application temporarily to restore SMS. Follow the in-app instructions and restore your previous default SMS app afterward.
- Android restrictions may limit call-log or SMS restoration depending on OS version and device manufacturer.
- The `premium` test flavor is not the public store build.
- A successful GitHub Actions build does not by itself mean Google Play Protect has cleared the APK.