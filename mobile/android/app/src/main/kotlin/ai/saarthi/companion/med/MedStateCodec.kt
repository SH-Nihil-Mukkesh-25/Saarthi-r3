package ai.saarthi.companion.med

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON form of [MedState] for on-phone storage. Decoding is forgiving: an unreadable entry is
 * dropped on its own, and unreadable input gives an empty state rather than a crash at alarm time.
 */
object MedStateCodec {
    private const val VERSION = 1

    fun encode(state: MedState): String = JSONObject().apply {
        put("v", VERSION)
        state.lastScanMs?.let { put("last_scan_ms", it) }
        put("reminders", JSONArray(state.reminders.map(::reminderJson)))
        put("doses", JSONArray(state.doses.map(::doseJson)))
    }.toString()

    fun decode(text: String?): MedState {
        if (text.isNullOrBlank()) return MedState()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return MedState()
        return MedState(
            reminders = objects(root.optJSONArray("reminders")).mapNotNull { runCatching { reminder(it) }.getOrNull() },
            doses = objects(root.optJSONArray("doses")).mapNotNull { runCatching { dose(it) }.getOrNull() },
            lastScanMs = if (root.has("last_scan_ms")) root.getLong("last_scan_ms") else null,
        )
    }

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private fun reminderJson(r: MedReminder) = JSONObject().apply {
        put("id", r.id)
        put("label", r.label)
        r.purpose?.let { put("purpose", it.wire) }
        put("times", JSONArray(r.times))
        put("days", JSONArray(r.days.sorted()))
        put("source", r.source.wire)
        put("active", r.active)
        put("activated_at_ms", r.activatedAtMs)
    }

    private fun reminder(o: JSONObject): MedReminder {
        val times = o.getJSONArray("times").let { a -> (0 until a.length()).map { a.getInt(it) } }
        val days = o.getJSONArray("days").let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
        return MedReminder(
            id = o.getString("id"),
            label = o.getString("label"),
            purpose = if (o.has("purpose")) Purpose.fromWire(o.getString("purpose")) ?: error("purpose") else null,
            times = times,
            days = days,
            source = ReminderSource.fromWire(o.getString("source")) ?: error("source"),
            active = o.getBoolean("active"),
            activatedAtMs = o.getLong("activated_at_ms"),
        )
    }

    private fun doseJson(d: Dose) = JSONObject().apply {
        put("reminder_id", d.reminderId)
        put("slot", d.slot)
        put("due_at_ms", d.dueAtMs)
        put("state", d.state.name)
        put("repeats", d.repeats)
        put("snoozes", d.snoozes)
        d.nextActionAtMs?.let { put("next_action_at_ms", it) }
        put("updated_at_ms", d.updatedAtMs)
        put("presented_via", d.presentedVia.name)
    }

    private fun dose(o: JSONObject) = Dose(
        reminderId = o.getString("reminder_id"),
        slot = o.getString("slot"),
        dueAtMs = o.getLong("due_at_ms"),
        state = DoseState.valueOf(o.getString("state")),
        repeats = o.getInt("repeats"),
        snoozes = o.getInt("snoozes"),
        nextActionAtMs = if (o.has("next_action_at_ms")) o.getLong("next_action_at_ms") else null,
        updatedAtMs = o.getLong("updated_at_ms"),
        presentedVia = Presentation.valueOf(o.getString("presented_via")),
    )
}
