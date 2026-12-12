package com.example.phonebackuppro

/** Everything you need to edit before publishing on Cafe Bazaar lives here. */
object Config {
    /**
     * RSA public key of your app, copied from the Cafe Bazaar developer panel
     * (Developer panel > your app > In-app billing). It is NOT written here: put it in the GitHub
     * Secret BAZAAR_RSA_KEY (or bazaarRsaKey in keystore.properties) and the build injects it.
     * Debug builds may leave it blank (Bazaar-only verification).
     */
    val BAZAAR_RSA_KEY: String = BuildConfig.BAZAAR_RSA_KEY

    /**
     * Two packages. Create these in-app products (one-time purchase) in the Bazaar panel:
     *  - PREMIUM_SKU "premium_access"  = BASIC package: calls, SMS, full backup, selection, advanced search, save anywhere,
     *                                    sharing, direct phone-to-phone transfer.
     *  - PRO_SKU "pro_access"          = PRO package: everything of Basic + advanced mode (deep search, file backup/restore,
     *                                    duplicates + recycle bin, automatic backup, APK backup and reinstall, calendar, MMS...).
     *  - PRO_UPGRADE_SKU "pro_upgrade" = Pro for people who already own Basic (set its price = Pro price - Basic price).
     *                                    Leave "" to hide the upgrade button.
     * Buying Pro (or the upgrade) includes Basic: nobody has to buy both.
     */
    const val PREMIUM_SKU = "premium_access"
    const val PRO_SKU = "pro_access"
    const val PRO_UPGRADE_SKU = "pro_upgrade"

    /**
     * People who bought the (then only) premium before this moment already got the advanced mode, so they keep it as a
     * thank-you: their Basic purchase counts as Pro. 0 disables this. (2026-12-10 00:00 UTC)
     */
    const val LEGACY_BASIC_KEEPS_PRO_BEFORE_MS = 1_796_860_800_000L

    /** true = the product is a subscription ("اشتراک"), false = one-time in-app product. */
    const val USE_SUBSCRIPTION = false

    /**
     * FALLBACK only. The app reads the real price from Cafe Bazaar at runtime (see BillingManager.fetchPrice),
     * so changing the price in the Bazaar panel is enough. This number is shown only until Bazaar answers
     * the first time (or if Bazaar is not installed).
     */
    const val PRICE_TOMAN = 200_000
    /** Same idea for the Pro package and for the Basic -> Pro upgrade (the real prices are set in the Bazaar panel). */
    const val PRO_PRICE_TOMAN = 400_000
    const val PRO_UPGRADE_PRICE_TOMAN = 200_000

    /**
     * Address of a small JSON file YOU host (GitHub raw, your site...) that controls updates:
     *   {"latestVersionCode": 4, "minVersionCode": 3, "latestVersionName": "2.2", "notes": "..."}
     * - latestVersionCode > installed  -> notification "new version available"
     * - minVersionCode    > installed  -> the app refuses to work until it is updated (forced update)
     * Leave blank to disable the check.
     */
    const val UPDATE_JSON_URL = ""

    /** How often (hours) the background update check runs and re-shows the update notification. */
    const val UPDATE_CHECK_HOURS = 3L

    /** How often (hours) the "buy premium" reminder notification may appear for free users. */
    const val REMINDER_HOURS = 6L

    const val DEVELOPER = "Mr.PC"
    const val BACKUP_FOLDER = "PhoneBackupPro"
}
