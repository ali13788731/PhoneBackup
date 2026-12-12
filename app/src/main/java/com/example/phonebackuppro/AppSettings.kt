package com.example.phonebackuppro

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** User settings, persisted in SharedPreferences and observable from Compose. */
class AppSettings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** 0 = follow system, 1 = light, 2 = dark */
    var themeMode by mutableIntStateOf(p.getInt("theme", 0))
        private set
    /** index into [Accents] */
    var accent by mutableIntStateOf(p.getInt("accent", 0))
        private set
    var animations by mutableStateOf(p.getBoolean("animations", true))
        private set
    var haptics by mutableStateOf(p.getBoolean("haptics", true))
        private set
    /** Contacts export format: false = JSON (restorable by this app), true = VCF (any phone). */
    var contactsVcf by mutableStateOf(p.getBoolean("vcf", false))
        private set
    var skipDuplicates by mutableStateOf(p.getBoolean("skipDup", true))
        private set
    var selectAllByDefault by mutableStateOf(p.getBoolean("selectAll", true))
        private set
    var reminders by mutableStateOf(p.getBoolean("reminders", true))
        private set
    /** false = simple mode (contacts / calls / messages), true = advanced mode (full feature catalog). */
    var advancedMode by mutableStateOf(p.getBoolean("advancedMode", false))
        private set
    fun updateAdvancedMode(v: Boolean) { advancedMode = v; p.edit().putBoolean("advancedMode", v).apply() }
    var lastBackup by mutableStateOf(p.getLong("lastBackup", 0L))
        private set
    /** Keep only the newest N saved backups of each kind in Downloads (0 = keep all). */
    var keepBackups by mutableIntStateOf(p.getInt("keepBackups", 0))
        private set
    /** Delete the oldest saved backups when together they take more than this many MB (0 = no limit). */
    var keepMaxMb by mutableIntStateOf(p.getInt("keepMaxMb", 0))
        private set
    /** Remind the user when no backup was made for this many days (0 = off). */
    var staleDays by mutableIntStateOf(p.getInt("staleDays", 14))
        private set
    /** Ask for the phone's screen lock (PIN / pattern / fingerprint) when the app is opened. */
    var appLock by mutableStateOf(p.getBoolean("appLock", false))
        private set
    fun updateKeepBackups(v: Int) { keepBackups = v; p.edit().putInt("keepBackups", v).apply() }
    fun updateKeepMaxMb(v: Int) { keepMaxMb = v; p.edit().putInt("keepMaxMb", v).apply() }
    fun updateStaleDays(v: Int) { staleDays = v; p.edit().putInt("staleDays", v).apply() }
    fun updateAppLock(v: Boolean) { appLock = v; p.edit().putBoolean("appLock", v).apply() }
    /** When the app was first used: the "no backup yet" reminder counts from here. */
    fun firstSeen(): Long {
        val v = p.getLong("firstSeen", 0L)
        if (v > 0L) return v
        val now = System.currentTimeMillis()
        p.edit().putLong("firstSeen", now).apply()
        return now
    }
    fun updateThemeMode(v: Int) { themeMode = v; p.edit().putInt("theme", v).apply() }
    fun updateAccent(v: Int) { accent = v; p.edit().putInt("accent", v).apply() }
    fun updateAnimations(v: Boolean) { animations = v; p.edit().putBoolean("animations", v).apply() }
    fun updateHaptics(v: Boolean) { haptics = v; p.edit().putBoolean("haptics", v).apply() }
    fun updateContactsVcf(v: Boolean) { contactsVcf = v; p.edit().putBoolean("vcf", v).apply() }
    fun updateSkipDuplicates(v: Boolean) { skipDuplicates = v; p.edit().putBoolean("skipDup", v).apply() }
    fun updateSelectAllByDefault(v: Boolean) { selectAllByDefault = v; p.edit().putBoolean("selectAll", v).apply() }
    fun updateReminders(v: Boolean) { reminders = v; p.edit().putBoolean("reminders", v).apply() }
    fun markBackupNow() {
        lastBackup = System.currentTimeMillis()
        p.edit().putLong("lastBackup", lastBackup).apply()
    }
}
