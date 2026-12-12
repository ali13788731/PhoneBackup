package com.example.phonebackuppro

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Single place that decides what each plan may do.
 *
 * Free:    contacts only: export all contacts into Downloads/PhoneBackupPro, restore them, browse and search.
 *          Calls and messages can be browsed, but backing them up / restoring them is paid.
 * Basic:   (the old "premium") calls, SMS, full backup, pick exactly which people to export, save the file
 *          anywhere, share, direct phone-to-phone transfer.
 * Pro:     everything of Basic + advanced mode (file backup, deep search, duplicates, automatic backup, APKs, calendar...).
 *          Buyers of Basic before [Config.LEGACY_BASIC_KEEPS_PRO_BEFORE_MS] keep Pro (they got it when it was included).
 *
 * The flag is written only by [BillingManager] after Cafe Bazaar confirmed the purchase.
 * If Bazaar cannot be reached the last confirmed state stays valid for [GRACE_MS] (30 days).
 */
class PlanManager(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("plan", Context.MODE_PRIVATE)

    init {
        // An app that has already talked to Bazaar before this version is an update, not a fresh install:
        // such users must not get the one-time "welcome" thank-you.
        if (!prefs.contains("thanked") && prefs.contains("verifiedAt")) prefs.edit().putBoolean("thanked", true).apply()
        // First start of the version with two packages: somebody who was already premium on this phone keeps everything.
        if (!prefs.contains("tier") && prefs.getBoolean("paid", false) && Config.LEGACY_BASIC_KEEPS_PRO_BEFORE_MS > 0L) {
            prefs.edit().putBoolean("legacyPro", true).apply()
        }
    }

    /** True until the one-time thank-you for a premium account found on a fresh install was shown. */
    fun needsThanks(): Boolean = !BuildConfig.DEMO_PREMIUM && !prefs.getBoolean("thanked", false)

    /** True once Bazaar answered at least once on this phone (the first run needs the internet for that). */
    fun checkedBefore(): Boolean = BuildConfig.DEMO_PREMIUM || prefs.getBoolean("checked", false) || prefs.contains("verifiedAt")

    fun markChecked() { prefs.edit().putBoolean("checked", true).apply() }

    fun markThanked() { prefs.edit().putBoolean("thanked", true).apply() }

    /** 0 = free, 1 = Basic, 2 = Pro. */
    var tier by mutableStateOf(compute())
        private set
    /** Basic or Pro: everything that used to be "premium" in the simple mode. */
    val isPaid: Boolean get() = tier >= 1
    /** Pro only: the advanced mode. */
    val isPro: Boolean get() = tier >= 2
    val canSelect get() = isPaid
    val canChooseLocation get() = isPaid

    private fun compute(): Int {
        if (BuildConfig.DEMO_PREMIUM) return 2   // premium test build: everything unlocked
        val paid = prefs.getBoolean("paid", false)
        // last time Bazaar really confirmed the purchase (old installs only had "verifiedAt")
        val at = prefs.getLong("okAt", prefs.getLong("verifiedAt", 0L))
        val age = System.currentTimeMillis() - at
        // age < 0 = the phone clock was moved back: do not lock the user out because of that
        if (!(paid && (age < GRACE_MS))) return 0
        val t = prefs.getInt("tier", 1).coerceIn(1, 2)
        return if (t == 1 && prefs.getBoolean("legacyPro", false)) 2 else t
    }

    /**
     * Price text exactly as Cafe Bazaar shows it (e.g. "۲۰۰٬۰۰۰ تومان"). Read from Bazaar every time
     * the app connects and cached, so a price change in the Bazaar panel appears in the app by itself.
     * Until Bazaar answers for the first time, [Config.PRICE_TOMAN] is shown.
     */
    var price by mutableStateOf(cachedPrice(ctx))
        private set
    var proPrice by mutableStateOf(cachedPrice(ctx, Config.PRO_SKU))
        private set
    var upgradePrice by mutableStateOf(cachedPrice(ctx, Config.PRO_UPGRADE_SKU))
        private set

    /** [sku] = the product the price belongs to. */
    fun updatePrice(sku: String, text: String) {
        if (text.isBlank()) return
        when (sku) {
            Config.PREMIUM_SKU -> { if (text != price) { prefs.edit().putString("price", text).apply(); price = text } }
            Config.PRO_SKU -> { if (text != proPrice) { prefs.edit().putString("price_pro", text).apply(); proPrice = text } }
            Config.PRO_UPGRADE_SKU -> { if (text != upgradePrice) { prefs.edit().putString("price_upgrade", text).apply(); upgradePrice = text } }
        }
    }

    /** Called with the verified state coming from Cafe Bazaar (a real purchase, or an explicit "restore"). */
    fun setVerified(paid: Boolean, level: Int = 1) {
        if (BuildConfig.DEMO_PREMIUM) return
        val now = System.currentTimeMillis()
        val e = prefs.edit().putBoolean("paid", paid).putLong("verifiedAt", now).putInt("misses", 0)
        if (paid) e.putLong("okAt", now).putInt("tier", level.coerceIn(1, 2))
        e.apply()
        tier = compute()
        info = readInfo()
    }

    /**
     * Bazaar answered "this account owns nothing". An explicit user check removes premium at once; a silent
     * background check does NOT (Bazaar sometimes answers with an empty list while it is starting, logged out or
     * offline-ish). A silent "no" only counts after 3 of them in a row AND no confirmation for 2 days.
     */
    fun reportNotOwned(explicit: Boolean) {
        if (BuildConfig.DEMO_PREMIUM) return
        if (explicit) { setVerified(false); return }
        if (!prefs.getBoolean("paid", false)) return
        val misses = prefs.getInt("misses", 0) + 1
        prefs.edit().putInt("misses", misses).apply()
        val okAt = prefs.getLong("okAt", prefs.getLong("verifiedAt", 0L))
        if (misses >= 3 && System.currentTimeMillis() - okAt > 2L * 24 * 60 * 60 * 1000) setVerified(false)
    }

    /** What Cafe Bazaar told us about the purchase (shown in the plan screen). */
    data class Info(
        val productId: String = "",
        val orderId: String = "",
        val purchaseTime: Long = 0L,
        val verifiedAt: Long = 0L
    )

    var info by mutableStateOf(readInfo())
        private set

    private fun readInfo() = if (BuildConfig.DEMO_PREMIUM) DemoData.purchaseInfo() else Info(
        prefs.getString("pid", "") ?: "",
        prefs.getString("order", "") ?: "",
        prefs.getLong("ptime", 0L),
        prefs.getLong("verifiedAt", 0L)
    )

    /** Saves the purchase record that Bazaar returned. Unknown fields stay empty. */
    fun setPurchase(productId: String, orderId: String, purchaseTime: Long) {
        val e = prefs.edit().putString("pid", productId).putString("order", orderId).putLong("ptime", purchaseTime)
        // a Basic purchase made before the two-package release keeps Pro (the advanced mode was part of it)
        if (productId == Config.PREMIUM_SKU && purchaseTime in 1 until Config.LEGACY_BASIC_KEEPS_PRO_BEFORE_MS) e.putBoolean("legacyPro", true)
        e.apply()
        tier = compute()
        info = readInfo()
        addHistory(productId, orderId, purchaseTime)
    }

    /** One line of the subscription history screen. */
    data class Entry(val productId: String, val orderId: String, val time: Long)

    /** Every purchase record Bazaar ever returned on this phone (newest first). */
    var history by mutableStateOf(readHistory())
        private set

    private fun readHistory(): List<Entry> {
        if (BuildConfig.DEMO_PREMIUM) return DemoData.history()
        return (prefs.getString("history", "") ?: "").lines().mapNotNull { l ->
            val a = l.split("|")
            if (a.size == 3) Entry(a[0], a[1], a[2].toLongOrNull() ?: 0L) else null
        }.sortedByDescending { it.time }
    }

    private fun addHistory(productId: String, orderId: String, time: Long) {
        if (BuildConfig.DEMO_PREMIUM || (orderId.isBlank() && time == 0L)) return
        val all = history
        if (all.any { it.orderId == orderId && it.time == time }) return
        val line = (all + Entry(productId, orderId, time)).joinToString("\n") { "${it.productId}|${it.orderId}|${it.time}" }
        prefs.edit().putString("history", line).apply()
        history = readHistory()
    }

    companion object {
        private const val GRACE_MS = 30L * 24 * 60 * 60 * 1000

        /** Last price read from Bazaar (or the fallback from Config). Also used by background notifications. */
        fun cachedPrice(ctx: Context, sku: String = Config.PREMIUM_SKU): String {
            val p = ctx.getSharedPreferences("plan", Context.MODE_PRIVATE)
            return when (sku) {
                Config.PRO_SKU -> p.getString("price_pro", null)?.takeIf { it.isNotBlank() } ?: "${Config.PRO_PRICE_TOMAN.fa()} تومان"
                Config.PRO_UPGRADE_SKU -> p.getString("price_upgrade", null)?.takeIf { it.isNotBlank() } ?: "${Config.PRO_UPGRADE_PRICE_TOMAN.fa()} تومان"
                else -> p.getString("price", null)?.takeIf { it.isNotBlank() } ?: "${Config.PRICE_TOMAN.fa()} تومان"
            }
        }
    }
}
