package ai.saarthi.history

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * U15 — on-device task outcomes for History and Learn (fixes B-05, B-08). Stores only a short task
 * label (the plan's goal or a curriculum title), the app, the time and the outcome. Never
 * transcripts, never screen content. Kept on the phone in app-private storage; the user can clear it.
 */
object TaskOutcomeLog {
    /**
     * ALREADY_DONE (Phase 1b B2): the goal was already true when guidance started. It is a success,
     * never a failure, but it does not count as practice (practicedTaskIds stays VERIFIED only).
     */
    enum class Outcome(val isSuccess: Boolean) {
        VERIFIED(true),
        ALREADY_DONE(true),
        UNVERIFIED(false),
        STOPPED(false),
    }

    data class Entry(
        val atMs: Long,
        val label: String,
        val taskId: String?,
        val packageName: String?,
        val outcome: Outcome,
    )

    const val MAX_ENTRIES = 50
    const val MAX_LABEL_CHARS = 80

    private const val PREFS = "saarthi_task_outcomes"
    private const val KEY_LOG = "log"
    private const val KEY_PENDING = "pending"

    // ---- pure (unit-tested) ----

    fun append(existingJson: String?, entry: Entry): String {
        val list = listOf(entry.copy(label = entry.label.trim().take(MAX_LABEL_CHARS))) + parse(existingJson)
        return JSONArray(list.take(MAX_ENTRIES).map(::toJson)).toString()
    }

    fun parse(json: String?): List<Entry> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::fromJson) }
    }

    fun practicedTaskIds(entries: List<Entry>): Set<String> =
        entries.filter { it.outcome == Outcome.VERIFIED }.mapNotNull { it.taskId }.toSet()

    fun toJson(e: Entry): JSONObject = JSONObject()
        .put("at", e.atMs)
        .put("label", e.label)
        .put("taskId", e.taskId ?: JSONObject.NULL)
        .put("package", e.packageName ?: JSONObject.NULL)
        .put("outcome", e.outcome.name)

    private fun fromJson(o: JSONObject): Entry? {
        val outcome = runCatching { Outcome.valueOf(o.optString("outcome")) }.getOrNull() ?: return null
        val label = o.optString("label").takeIf { it.isNotBlank() } ?: return null
        return Entry(
            atMs = o.optLong("at"),
            label = label,
            taskId = o.optString("taskId").takeIf { !o.isNull("taskId") && it.isNotBlank() },
            packageName = o.optString("package").takeIf { !o.isNull("package") && it.isNotBlank() },
            outcome = outcome,
        )
    }

    // ---- storage ----

    /** Called when guidance starts: remembers what is being guided until the session ends. */
    fun beginSession(context: Context, label: String?, taskId: String?, packageName: String?) {
        // A guide still open from before was replaced by this one: record it as stopped.
        finishSession(context, Outcome.STOPPED)
        val clean = label?.trim()?.takeIf { it.isNotEmpty() }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (clean == null) {
            prefs.edit().remove(KEY_PENDING).apply()
            return
        }
        val pending = JSONObject()
            .put("label", clean.take(MAX_LABEL_CHARS))
            .put("taskId", taskId ?: JSONObject.NULL)
            .put("package", packageName ?: JSONObject.NULL)
        prefs.edit().putString(KEY_PENDING, pending.toString()).apply()
    }

    /** Records the outcome once per session; later calls for the same session do nothing. */
    /** Records the outcome of the session in progress; returns the entry, or null when none was open. */
    fun finishSession(context: Context, outcome: Outcome, nowMs: Long = System.currentTimeMillis()): Entry? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = prefs.getString(KEY_PENDING, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val entry = Entry(
            atMs = nowMs,
            label = pending.optString("label"),
            taskId = pending.optString("taskId").takeIf { !pending.isNull("taskId") && it.isNotBlank() },
            packageName = pending.optString("package").takeIf { !pending.isNull("package") && it.isNotBlank() },
            outcome = outcome,
        )
        prefs.edit()
            .putString(KEY_LOG, append(prefs.getString(KEY_LOG, null), entry))
            .remove(KEY_PENDING)
            .apply()
        return entry
    }

    fun read(context: Context): List<Entry> =
        parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LOG, null))

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
