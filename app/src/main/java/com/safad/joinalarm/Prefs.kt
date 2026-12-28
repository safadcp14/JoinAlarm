package com.safad.joinalarm

import android.content.Context

object Prefs {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("join_alarm", Context.MODE_PRIVATE)

    fun apiId(ctx: Context): Int = prefs(ctx).getInt("api_id", 0)
    fun apiHash(ctx: Context): String = prefs(ctx).getString("api_hash", "") ?: ""
    fun phone(ctx: Context): String = prefs(ctx).getString("phone", "") ?: ""
    fun channel(ctx: Context): String = prefs(ctx).getString("channel", "") ?: ""
    fun chatId(ctx: Context): Long = prefs(ctx).getLong("chat_id", 0L)
    fun target(ctx: Context): Int = prefs(ctx).getInt("target", 1000)
    fun intervalSec(ctx: Context): Int =
        prefs(ctx).getInt("interval", 60).coerceAtLeast(30)
    fun alarmed(ctx: Context): Boolean = prefs(ctx).getBoolean("alarmed", false)
    fun lastCount(ctx: Context): Int = prefs(ctx).getInt("last_count", 0)

    fun saveSettings(
        ctx: Context,
        apiId: Int,
        apiHash: String,
        phone: String,
        channel: String,
        target: Int,
        interval: Int
    ) {
        val oldTarget = target(ctx)
        val oldChannel = channel(ctx)
        val e = prefs(ctx).edit()
            .putInt("api_id", apiId)
            .putString("api_hash", apiHash.trim())
            .putString("phone", phone.trim())
            .putString("channel", channel.trim())
            .putInt("target", target)
            .putInt("interval", interval.coerceAtLeast(30))
        if (oldTarget != target || oldChannel != channel.trim()) {
            e.putBoolean("alarmed", false)
            if (oldChannel != channel.trim()) {
                e.putLong("chat_id", 0L)
                e.putString("chat_title", "")
            }
        }
        e.apply()
    }

    fun setChatId(ctx: Context, id: Long) {
        prefs(ctx).edit().putLong("chat_id", id).apply()
    }

    fun setAlarmed(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean("alarmed", value).apply()
    }

    fun setLastCount(ctx: Context, value: Int) {
        prefs(ctx).edit().putInt("last_count", value).apply()
    }

    fun chatTitle(ctx: Context): String = prefs(ctx).getString("chat_title", "") ?: ""

    fun setChatTitle(ctx: Context, title: String) {
        prefs(ctx).edit().putString("chat_title", title.trim()).apply()
    }

    fun lastCheckedAt(ctx: Context): Long = prefs(ctx).getLong("last_checked_at", 0L)

    fun setLastCheckedAt(ctx: Context, value: Long) {
        prefs(ctx).edit().putLong("last_checked_at", value).apply()
    }
}
