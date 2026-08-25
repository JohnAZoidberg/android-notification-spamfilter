package app.notifblock

import android.content.Context

/** User preferences. */
object Prefs {
    private const val PREFS = "notifblock"
    private const val KEY_PAUSED = "paused"
    private const val KEY_RETENTION_DAYS = "retention_days"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Paused = keep logging history but never cancel/snooze anything. */
    fun paused(c: Context): Boolean = prefs(c).getBoolean(KEY_PAUSED, false)
    fun setPaused(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_PAUSED, v).apply()

    fun retentionDays(c: Context): Int = prefs(c).getInt(KEY_RETENTION_DAYS, 30)
    fun setRetentionDays(c: Context, v: Int) = prefs(c).edit().putInt(KEY_RETENTION_DAYS, v).apply()
}
