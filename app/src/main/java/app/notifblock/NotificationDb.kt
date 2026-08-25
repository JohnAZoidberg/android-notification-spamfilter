package app.notifblock

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** What the service did with a notification. */
object Action {
    const val NONE = "NONE"       // logged to history, no rule matched
    const val LOGGED = "LOGGED"   // rule matched in dry-run (or blocking was suppressed)
    const val BLOCKED = "BLOCKED" // cancelled
    const val SNOOZED = "SNOOZED" // ongoing/non-clearable, snoozed instead
}

/** Review state of a quarantined item. */
object Reviewed {
    const val NEW = 0
    const val DISMISSED = 1 // user confirmed spam
    const val KEPT = 2      // user said "not spam"
}

class NotificationDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "notifications.db", null, 1) {

    data class Entry(
        val id: Long,
        val sbnKey: String,
        val pkg: String,
        val appLabel: String,
        val channelId: String,
        val title: String,
        val text: String,
        val category: String,
        val postTime: Long,
        val ongoing: Boolean,
        val ruleId: Long?,
        val ruleName: String?,
        val action: String,
        val reviewed: Int,
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sbn_key TEXT NOT NULL,
                pkg TEXT NOT NULL,
                app_label TEXT NOT NULL,
                channel_id TEXT NOT NULL,
                title TEXT NOT NULL,
                text TEXT NOT NULL,
                category TEXT NOT NULL,
                post_time INTEGER NOT NULL,
                ongoing INTEGER NOT NULL,
                rule_id INTEGER,
                rule_name TEXT,
                action TEXT NOT NULL,
                reviewed INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX idx_post_time ON notifications(post_time)")
        db.execSQL("CREATE INDEX idx_action ON notifications(action)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insert(
        sbnKey: String, pkg: String, appLabel: String, channelId: String,
        title: String, text: String, category: String, postTime: Long,
        ongoing: Boolean, ruleId: Long?, ruleName: String?, action: String,
    ): Long = writableDatabase.insert(TABLE, null, ContentValues().apply {
        put("sbn_key", sbnKey)
        put("pkg", pkg)
        put("app_label", appLabel)
        put("channel_id", channelId)
        put("title", title)
        put("text", text)
        put("category", category)
        put("post_time", postTime)
        put("ongoing", if (ongoing) 1 else 0)
        if (ruleId != null) put("rule_id", ruleId)
        if (ruleName != null) put("rule_name", ruleName)
        put("action", action)
        put("reviewed", Reviewed.NEW)
    })

    /** A repost with unchanged content just bumps the existing row's time. */
    fun touch(id: Long, postTime: Long) {
        writableDatabase.execSQL(
            "UPDATE $TABLE SET post_time=? WHERE id=?", arrayOf<Any>(postTime, id)
        )
    }

    fun setReviewed(id: Long, state: Int) {
        writableDatabase.execSQL(
            "UPDATE $TABLE SET reviewed=? WHERE id=?", arrayOf<Any>(state, id)
        )
    }

    fun list(blockedOnly: Boolean, limit: Int = 500): List<Entry> {
        val where = if (blockedOnly) "WHERE action IN ('${Action.BLOCKED}','${Action.SNOOZED}')" else ""
        return readableDatabase.rawQuery(
            "SELECT * FROM $TABLE $where ORDER BY post_time DESC LIMIT $limit", null
        ).use { c -> generateSequence { if (c.moveToNext()) c.toEntry() else null }.toList() }
    }

    fun get(id: Long): Entry? =
        readableDatabase.rawQuery("SELECT * FROM $TABLE WHERE id=?", arrayOf(id.toString()))
            .use { c -> if (c.moveToNext()) c.toEntry() else null }

    fun countBlockedSince(time: Long): Int = intQuery(
        "SELECT COUNT(*) FROM $TABLE WHERE action IN ('${Action.BLOCKED}','${Action.SNOOZED}') AND post_time>=$time"
    )

    fun countBlocked(): Int = countBlockedSince(0)

    fun countQuarantine(): Int = intQuery(
        "SELECT COUNT(*) FROM $TABLE WHERE action IN ('${Action.BLOCKED}','${Action.SNOOZED}') AND reviewed=${Reviewed.NEW}"
    )

    fun prune(cutoffTime: Long) {
        writableDatabase.execSQL("DELETE FROM $TABLE WHERE post_time < ?", arrayOf(cutoffTime))
    }

    /** rule_id → number of history rows it matched, for the rules list. */
    fun hitCounts(): Map<Long, Int> =
        readableDatabase.rawQuery(
            "SELECT rule_id, COUNT(*) FROM $TABLE WHERE rule_id IS NOT NULL GROUP BY rule_id", null
        ).use { c ->
            val out = HashMap<Long, Int>()
            while (c.moveToNext()) out[c.getLong(0)] = c.getInt(1)
            out
        }

    private fun intQuery(sql: String): Int =
        readableDatabase.rawQuery(sql, null).use { c -> if (c.moveToNext()) c.getInt(0) else 0 }

    private fun Cursor.toEntry() = Entry(
        id = getLong(getColumnIndexOrThrow("id")),
        sbnKey = getString(getColumnIndexOrThrow("sbn_key")),
        pkg = getString(getColumnIndexOrThrow("pkg")),
        appLabel = getString(getColumnIndexOrThrow("app_label")),
        channelId = getString(getColumnIndexOrThrow("channel_id")),
        title = getString(getColumnIndexOrThrow("title")),
        text = getString(getColumnIndexOrThrow("text")),
        category = getString(getColumnIndexOrThrow("category")),
        postTime = getLong(getColumnIndexOrThrow("post_time")),
        ongoing = getInt(getColumnIndexOrThrow("ongoing")) != 0,
        ruleId = getColumnIndexOrThrow("rule_id").let { if (isNull(it)) null else getLong(it) },
        ruleName = getColumnIndexOrThrow("rule_name").let { if (isNull(it)) null else getString(it) },
        action = getString(getColumnIndexOrThrow("action")),
        reviewed = getInt(getColumnIndexOrThrow("reviewed")),
    )

    companion object {
        private const val TABLE = "notifications"
    }
}
