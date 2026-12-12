# Privacy Policy — Phone Backup

**Developer:** Mr.PC  
**Application:** Phone Backup  
**Package name:** `ir.mrpc.phonebackuppro`  
**Last updated:** December 9, 2026

This policy explains how Phone Backup accesses and handles information when you use its backup and restore features.

## 1. Information the app accesses

Depending on the features you choose and the Android permissions you grant, Phone Backup may access:

- **Contacts:** to read contacts for backup and write contacts during restoration.
- **SMS messages:** to read messages for backup and restore messages where supported by Android.
- **Call history:** to read call-log entries for backup and restore call history where Android permits.
- **Backup files:** to create, locate, read, restore, share, or delete backup files at your direction.
- **Contact details:** besides names, numbers and e-mail addresses, the small contact picture, postal addresses and your contact groups, so they can be restored.
- **Photos, videos, audio and documents (advanced mode):** to find, copy and restore the files you choose. "All files access" is requested only if you enable it for the deep search.
- **Installed apps list and APK files (advanced mode):** to list your apps, copy their APKs into your backup folder and, when you tap "Install", hand them to Android's own installer (Android asks you to confirm every installation).
- **Calendar:** to export events and, when you ask, to add them back.
- **MMS:** to export multimedia messages and their attachments (export only; Android does not allow restoring MMS).
- **Notifications:** to show app notifications if you allow them, including a progress notification while a long backup runs in the background and an optional reminder when you have not backed up for some days.

The app requests Android permissions for the operations that need them. You can manage granted permissions in Android settings. If you deny a permission, the related backup or restore feature may not work.

## 2. Local storage and backup files

Backup data is saved in files on your device, in a location selected or managed through the app and Android's file access mechanisms. The app uses those files to restore the data when you request it.

Local backup and restore operations do not use the network. The app requests the Android `INTERNET` permission only for the optional **direct phone-to-phone transfer**, which you start yourself: one phone listens on your local network (the same Wi-Fi, or a hotspot) and shows a QR code and a one-time code; the other phone connects to it. The data is encrypted with AES-256-GCM using that code, travels only between the two phones, and the receiver refuses any address outside the local network. No server of ours is involved, nothing is sent to the internet, and the current version of the app does not contact any internet server.

Backup files can contain sensitive personal information. Keep them secure and delete copies you no longer need.

**Encryption.** You can set a backup password in Settings. Backup files are then encrypted on your device with AES-256-GCM (key derived from your password with PBKDF2). The password is not sent anywhere. To let scheduled backups run without asking, it is kept on the device encrypted with a key held in the Android Keystore. Phone Backup cannot recover a forgotten password, and without it encrypted backups cannot be opened. Copied media files and APKs are stored as they are.

**Recycle bin.** Duplicate files you choose to remove are moved to a private recycle folder of the app and deleted automatically after 30 days, or earlier if you empty it.

**App lock.** If you enable it, Phone Backup asks for your phone's screen lock when it opens and hides its screen from the recent-apps view and screenshots.

**Error log.** If the app crashes, the technical error text is saved on your device only. Nothing is sent automatically; you may choose to share it from Settings.

## 3. Sharing

A backup file leaves the app's local storage only when you explicitly choose a sharing action and select a destination. The handling of the file after you share it is governed by the destination service or app.

## 4. Cafe Bazaar payments

The app includes Cafe Bazaar billing integration for in-app purchases. Purchase and payment operations are handled through Cafe Bazaar and are subject to Cafe Bazaar's terms and privacy policy. Phone Backup does not need your bank card details to perform local backups.

## 5. Default SMS application

Android may require Phone Backup to become the device's default SMS application to restore SMS messages. The app requests this role only when the SMS restore flow requires it. Follow the app's instructions to return to your preferred default SMS application after restoration.

While any app is assigned the default SMS role, Android may route relevant SMS/MMS events to it according to the operating system's rules.

## 6. Data retention and deletion

Backup files remain on your device until you delete them through the app or your file manager. Uninstalling the app may not delete files stored outside the app-specific directory. Shared or copied backup files must be deleted separately from each destination.

## 7. Changes to this policy

This policy may be updated when app functionality, permissions, or data handling changes. The latest version will be published at this URL.

## 8. Contact

For privacy questions, contact:

- **Email:** ali_faraji78@yahoo.com
- **Developer:** Mr.PC

## Version 3.0 additions: permissions and why

Each permission is requested only when you open the feature that needs it, with a plain explanation shown before the Android dialog (also listed in the in-app "Privacy & permissions" page).

- **Internet / network state:** used only on first launch to check the internet is on so the app can ask Cafe Bazaar which plan was purchased. Phone-to-phone transfer does not use the internet.
- **Camera:** only to scan the sender's QR code. The image is analysed on screen and never stored or sent.
- **Nearby Wi-Fi devices (Android 13+, flagged "never for location") / Location (Android 12 and older):** required by Android only to create the direct Wi-Fi Direct link between two phones. Your location is never read, stored or sent.
- **Wi-Fi / network state changes:** to create and join that private link.
- **Photos, videos, audio; all-files access; installed-apps list:** to list, preview and select your own files (all-files access only for the optional "deep search"; installed-apps list only to back up/transfer APKs). Nothing leaves the phone unless you choose to send it.
- Files received by direct transfer are saved in `PhoneBackupPro` folders (Pictures, Movies, Music, Download). Transfers are encrypted with AES-256-GCM using a one-time code and go only between the two phones.
