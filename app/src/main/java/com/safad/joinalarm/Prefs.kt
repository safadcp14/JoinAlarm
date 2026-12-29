package com.safad.joinalarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One monitored channel/group and its own alarm target/state.
 * [input] is what the user typed/picked: "@username" or a numeric chat ID.
 * Stored as a JSON array under "channels_json"; the legacy single-channel
 * keys are kept synced to the first entry so an older build can still read it.
 */
data class ChannelAlert(
    val input: String,
    var chatId: Long = 0L,
    var title: String = "",
    var target: Int = 1000,
    var lastCount: Int = 0,
    var lastCheckedAt: Long = 0L,
    var alarmed: Boolean = false
) {
    val displayName: String get() = title.ifBlank { input }
}

object Prefs {
    private const val KEY_CHANNELS = "channels_json"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("join_alarm", Context.MODE_PRIVATE)

    fun apiId(ctx: Context): Int = prefs(ctx).getInt("api_id", 0)
    fun apiHash(ctx: Context): String = prefs(ctx).getString("api_hash", "") ?: ""
    fun phone(ctx: Context): String = prefs(ctx).getString("phone", "") ?: ""
    fun intervalSec(ctx: Context): Int =
        prefs(ctx).getInt("interval", 60).coerceAtLeast(30)

    fun saveCredentials(ctx: Context, apiId: Int, apiHash: String, phone: String) {
        prefs(ctx).edit()
            .putInt("api_id", apiId)
            .putString("api_hash", apiHash.trim())
            .putString("phone", phone.trim())
            .apply()
    }

    fun setInterval(ctx: Context, interval: Int) {
        prefs(ctx).edit().putInt("interval", interval.coerceAtLeast(30)).apply()
    }

    /** Whether the user left monitoring ON. Survives reboot/process death so
     *  the boot receiver, watchdog and app-open auto-resume can revive it.
     *  Set only by explicit Start/Stop (and logout); never cleared by an
     *  OS kill, otherwise resurrection would be impossible. commit() because
     *  this infrequent flag must be durable even if the process dies at once. */
    fun monitoringEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean("monitoring_enabled", false)

    fun setMonitoringEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("monitoring_enabled", enabled).commit()
    }

    // ------------------------------------------------------------------
    // Channels
    // ------------------------------------------------------------------

    fun channels(ctx: Context): List<ChannelAlert> {
        val p = prefs(ctx)
        if (p.contains(KEY_CHANNELS)) {
            try {
                val arr = JSONArray(p.getString(KEY_CHANNELS, "[]") ?: "[]")
                return List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    ChannelAlert(
                        input = o.optString("input"),
                        chatId = o.optLong("chatId"),
                        title = o.optString("title"),
                        target = o.optInt("target", 1000),
                        lastCount = o.optInt("lastCount"),
                        lastCheckedAt = o.optLong("lastCheckedAt"),
                        alarmed = o.optBoolean("alarmed")
                    ).let { if (it.input.isBlank()) null else it }
                }.filterNotNull()
            } catch (_: Exception) {
                // Corrupt JSON: fall through to the legacy single channel.
            }
        }
        // One-time migration from the old single-channel keys.
        val legacyInput = p.getString("channel", "")?.trim().orEmpty()
        if (legacyInput.isBlank()) return emptyList()
        val migrated = listOf(
            ChannelAlert(
                input = legacyInput,
                chatId = p.getLong("chat_id", 0L),
                title = p.getString("chat_title", "") ?: "",
                target = p.getInt("target", 1000),
                lastCount = p.getInt("last_count", 0),
                lastCheckedAt = p.getLong("last_checked_at", 0L),
                alarmed = p.getBoolean("alarmed", false)
            )
        )
        saveChannels(ctx, migrated)
        return migrated
    }

    private fun saveChannels(ctx: Context, list: List<ChannelAlert>) {
        val arr = JSONArray()
        list.forEach { ch ->
            arr.put(
                JSONObject()
                    .put("input", ch.input)
                    .put("chatId", ch.chatId)
                    .put("title", ch.title)
                    .put("target", ch.target)
                    .put("lastCount", ch.lastCount)
                    .put("lastCheckedAt", ch.lastCheckedAt)
                    .put("alarmed", ch.alarmed)
            )
        }
        val first = list.firstOrNull()
        prefs(ctx).edit()
            .putString(KEY_CHANNELS, arr.toString())
            // Legacy keys mirror the first channel (downgrade/migration safety).
            .putString("channel", first?.input ?: "")
            .putLong("chat_id", first?.chatId ?: 0L)
            .putString("chat_title", first?.title ?: "")
            .putInt("target", first?.target ?: 1000)
            .putBoolean("alarmed", first?.alarmed ?: false)
            .putInt("last_count", first?.lastCount ?: 0)
            .putLong("last_checked_at", first?.lastCheckedAt ?: 0L)
            .apply()
    }

    fun hasChannels(ctx: Context): Boolean = channels(ctx).isNotEmpty()

    fun findChannelByInput(ctx: Context, input: String): ChannelAlert? =
        channels(ctx).firstOrNull { it.input.equals(input.trim(), ignoreCase = true) }

    fun findChannelByChatId(ctx: Context, chatId: Long): ChannelAlert? {
        if (chatId == 0L) return null
        return channels(ctx).firstOrNull { it.chatId == chatId }
    }

    /** Adds a channel, or returns/updates the existing one if already monitored. */
    fun addChannel(ctx: Context, input: String, target: Int, title: String = ""): ChannelAlert {
        val trimmed = input.trim()
        val numeric = trimmed.toLongOrNull()
        val list = channels(ctx).toMutableList()
        val existing = list.firstOrNull { it.input.equals(trimmed, ignoreCase = true) }
            ?: numeric?.let { id -> list.firstOrNull { it.chatId == id } }
        if (existing != null) {
            if (existing.target != target) {
                existing.target = target
                existing.alarmed = false
            }
            if (title.isNotBlank()) existing.title = title.trim()
            if (numeric != null && existing.chatId == 0L) existing.chatId = numeric
            saveChannels(ctx, list)
            return existing
        }
        val created = ChannelAlert(
            input = trimmed,
            chatId = numeric ?: 0L,
            title = title.trim(),
            target = target
        )
        list.add(created)
        saveChannels(ctx, list)
        return created
    }

    fun removeChannel(ctx: Context, input: String): Boolean {
        val list = channels(ctx).toMutableList()
        val removed = list.removeAll { it.input.equals(input.trim(), ignoreCase = true) }
        if (removed) saveChannels(ctx, list)
        return removed
    }

    /** Replaces a channel's input/target (Edit form) and resets its resolved state. */
    fun updateChannelInput(
        ctx: Context,
        oldInput: String,
        newInput: String,
        newTarget: Int,
        title: String = ""
    ): ChannelAlert? {
        val list = channels(ctx).toMutableList()
        val existing = list.firstOrNull { it.input.equals(oldInput.trim(), ignoreCase = true) }
            ?: return null
        val trimmed = newInput.trim()
        existing.chatId = trimmed.toLongOrNull() ?: 0L
        existing.title = title.trim()
        existing.target = newTarget
        existing.lastCount = 0
        existing.lastCheckedAt = 0L
        existing.alarmed = false
        // input is a val key: swap the element with a copy carrying the new one.
        val index = list.indexOf(existing)
        val updated = existing.copy(input = trimmed)
        list[index] = updated
        saveChannels(ctx, list)
        return updated
    }

    fun updateChannelTarget(ctx: Context, input: String, target: Int): Boolean {
        val list = channels(ctx).toMutableList()
        val existing = list.firstOrNull { it.input.equals(input.trim(), ignoreCase = true) }
            ?: return false
        existing.target = target
        existing.alarmed = false
        saveChannels(ctx, list)
        return true
    }

    /** Persists a mutated entry (matched by input). Returns false if gone. */
    fun updateChannel(ctx: Context, updated: ChannelAlert): Boolean {
        val list = channels(ctx).toMutableList()
        val index = list.indexOfFirst { it.input.equals(updated.input.trim(), ignoreCase = true) }
        if (index < 0) return false
        list[index] = updated
        saveChannels(ctx, list)
        return true
    }

    fun setChannelResolved(ctx: Context, input: String, chatId: Long, title: String = "") {
        val list = channels(ctx).toMutableList()
        val existing = list.firstOrNull { it.input.equals(input.trim(), ignoreCase = true) }
        if (existing == null) {
            list.add(ChannelAlert(input = input.trim(), chatId = chatId, title = title.trim()))
        } else {
            existing.chatId = chatId
            if (title.isNotBlank()) existing.title = title.trim()
            existing.alarmed = false
        }
        saveChannels(ctx, list)
    }
}
