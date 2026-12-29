package com.safad.joinalarm

import android.content.Context
import android.os.Build
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File

object TdManager {
    interface Listener {
        fun onStatus(text: String)
        fun onCount(chatId: Long, count: Int)
        fun onChats(chats: List<Pair<Long, String>>) {}
        fun onAuthState(stateName: String, ready: Boolean) {}
        fun onChannelResolved(success: Boolean) {}
    }

    // Multiple listeners: the UI (MainActivity) and the background service
    // (PollService notification) / watchdog both need status + counts.
    // CopyOnWriteArrayList: iteration is thread-safe without locking.
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }
    @Volatile var ready: Boolean = false
        private set
    @Volatile var authStateName: String = "not started"
        private set

    private var client: Client? = null
    private var appContext: Context? = null

    private fun status(text: String) {
        listeners.forEach { try { it.onStatus(text) } catch (_: Exception) {} }
    }

    fun start(ctx: Context) {
        appContext = ctx.applicationContext
        if (client != null) return
        if (Prefs.apiId(ctx) == 0 || Prefs.apiHash(ctx).isBlank()) {
            status("Enter API ID and API hash first")
            return
        }
        status("Starting TDLib...")
        client = Client.create(
            { update -> handleUpdate(update) },
            { e -> status("Update error: ${e.message}") },
            { e -> status("TDLib error: ${e.message}") }
        )
    }

    private fun send(query: TdApi.Function<*>, handler: ((TdApi.Object) -> Unit)? = null) {
        val c = client
        if (c == null) {
            status("TDLib not started")
            return
        }
        c.send(query) { result -> handler?.invoke(result) }
    }

    private fun handleResultError(result: TdApi.Object, label: String) {
        if (result is TdApi.Error) {
            status("$label failed ${result.code}: ${result.message}")
        } else {
            status("$label ok")
        }
    }

    private fun handleUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuth(update.authorizationState)
            is TdApi.UpdateChatPendingJoinRequests -> {
                val ctx = appContext ?: return
                if (Prefs.findChannelByChatId(ctx, update.chatId) != null) {
                    onCount(update.chatId, update.pendingJoinRequests?.totalCount ?: 0)
                }
            }
            is TdApi.UpdateConnectionState -> {
                status("Connection: ${update.state.javaClass.simpleName}")
            }
        }
    }

    private fun handleAuth(state: TdApi.AuthorizationState) {
        val ctx = appContext ?: return
        authStateName = state.javaClass.simpleName
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val dbDir = File(ctx.filesDir, "tdlib").apply { mkdirs() }
                val filesDir = File(ctx.filesDir, "tdlib-files").apply { mkdirs() }
                send(
                    TdApi.SetTdlibParameters(
                        false,
                        dbDir.absolutePath,
                        filesDir.absolutePath,
                        ByteArray(0),
                        false,
                        true,
                        false,
                        false,
                        Prefs.apiId(ctx),
                        Prefs.apiHash(ctx),
                        "en",
                        Build.MODEL ?: "Android",
                        Build.VERSION.RELEASE ?: "",
                        "1.0"
                    )
                ) { handleResultError(it, "Set parameters") }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                val phone = Prefs.phone(ctx)
                if (phone.isNotBlank()) {
                    send(TdApi.SetAuthenticationPhoneNumber(phone, null)) {
                        handleResultError(it, "Phone")
                    }
                } else {
                    status("Enter phone number, then Save + Login")
                }
            }
            is TdApi.AuthorizationStateWaitCode -> {
                status("Code sent. Enter code from Telegram/SMS, then Send Code")
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                status("Enter 2FA password, then Send Password. Hint: ${state.passwordHint}")
            }
            is TdApi.AuthorizationStateReady -> {
                ready = true
                status("Logged in. Checking...")
                loadChats { checkNow() }
            }
            is TdApi.AuthorizationStateClosed -> {
                ready = false
                client = null
                status("TDLib closed. Tap Save + Login to restart")
            }
            else -> status("Auth state: $authStateName")
        }
        listeners.forEach { try { it.onAuthState(authStateName, ready) } catch (_: Exception) {} }
    }

    fun submitPhone(ctx: Context, phone: String) {
        start(ctx)
        if (authStateName == "AuthorizationStateWaitPhoneNumber") {
            send(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null)) {
                handleResultError(it, "Phone")
            }
        } else if (ready) {
            status("Already logged in")
        } else {
            status("Waiting for TDLib auth state: $authStateName")
        }
    }

    fun submitCode(code: String) {
        send(TdApi.CheckAuthenticationCode(code.trim())) {
            handleResultError(it, "Code")
        }
    }

    fun submitPassword(password: String) {
        send(TdApi.CheckAuthenticationPassword(password)) {
            handleResultError(it, "Password")
        }
    }

    fun logout() {
        ready = false
        send(TdApi.LogOut()) { handleResultError(it, "Logout") }
    }

    private fun loadChats(done: () -> Unit) {
        if (!ready) {
            done()
            return
        }
        send(TdApi.LoadChats(TdApi.ChatListMain(), 100)) {
            send(TdApi.GetChats(TdApi.ChatListMain(), 100)) {
                done()
            }
        }
    }

    /** Resolves one monitored channel (by its typed/picked input) to a chat ID. */
    fun resolveChannel(ctx: Context, input: String) {
        start(ctx)
        if (!ready) {
            status("Not logged in yet")
            return
        }
        val trimmed = input.trim()
        if (trimmed.isBlank()) {
            status("Enter @username or chat ID")
            return
        }
        val numeric = trimmed.toLongOrNull()
        if (numeric != null) {
            Prefs.setChannelResolved(ctx, trimmed, numeric)
            status("Chat ID saved: $numeric. Checking...")
            listeners.forEach { try { it.onChannelResolved(true) } catch (_: Exception) {} }
            loadChats { checkChannel(numeric, trimmed) }
            return
        }
        val username = trimmed.substringAfterLast("/").removePrefix("@")
        status("Resolving @$username...")
        send(TdApi.SearchPublicChat(username)) { result ->
            when (result) {
                is TdApi.Chat -> {
                    Prefs.setChannelResolved(ctx, trimmed, result.id, result.title)
                    status("Channel: ${result.title}\nid=${result.id}\nChecking...")
                    listeners.forEach { try { it.onChannelResolved(true) } catch (_: Exception) {} }
                    result.pendingJoinRequests?.let { onCount(result.id, it.totalCount) }
                    checkChannel(result.id, result.title)
                }
                is TdApi.Error -> {
                    status("Resolve failed for @$username ${result.code}: ${result.message}")
                    listeners.forEach { try { it.onChannelResolved(false) } catch (_: Exception) {} }
                }
            }
        }
    }

    fun listChats(ctx: Context) {
        start(ctx)
        if (!ready) {
            status("Not logged in yet")
            return
        }
        status("Loading chats...")
        loadChats {
            send(TdApi.GetChats(TdApi.ChatListMain(), 100)) { result ->
                when (result) {
                    is TdApi.Chats -> {
                        val ids = result.chatIds
                        if (ids.isEmpty()) {
                            status("No chats loaded")
                            return@send
                        }
                        val pairs = mutableListOf<Pair<Long, String>>()
                        var remaining = ids.size
                        for (id in ids) {
                            send(TdApi.GetChat(id)) { r ->
                                synchronized(pairs) {
                                    if (r is TdApi.Chat) {
                                        pairs.add(r.id to r.title)
                                    }
                                    remaining--
                                    if (remaining == 0) {
                                        val sorted = pairs.sortedBy { it.second }
                                        listeners.forEach { try { it.onChats(sorted) } catch (_: Exception) {} }
                                        status("Loaded ${sorted.size} chats — choose your channel from the list")
                                    }
                                }
                            }
                        }
                    }
                    is TdApi.Error -> status("List failed ${result.code}: ${result.message}")
                }
            }
        }
    }

    /** Checks every monitored channel; unresolved ones are resolved first. */
    fun checkNow() {
        val ctx = appContext ?: return
        if (!ready) {
            status("Not logged in yet")
            return
        }
        val channels = Prefs.channels(ctx)
        if (channels.isEmpty()) {
            status("Set a channel first")
            return
        }
        for (channel in channels) {
            if (channel.chatId == 0L) {
                resolveChannel(ctx, channel.input)
            } else {
                checkChannel(channel.chatId, channel.displayName)
            }
        }
    }

    private fun checkChannel(chatId: Long, label: String) {
        send(TdApi.GetChatJoinRequests(chatId, "", "", null, 1)) { result ->
            when (result) {
                is TdApi.ChatJoinRequests -> onCount(chatId, result.totalCount)
                is TdApi.Error -> status("Check failed for $label ${result.code}: ${result.message}")
            }
        }
    }

    private fun onCount(chatId: Long, count: Int) {
        val ctx = appContext ?: return
        val channel = Prefs.findChannelByChatId(ctx, chatId) ?: return
        channel.lastCount = count
        channel.lastCheckedAt = System.currentTimeMillis()
        val shouldFire = count >= channel.target && !channel.alarmed
        if (count < channel.target && channel.alarmed) {
            channel.alarmed = false
        }
        // Fire BEFORE persisting alarmed=true: if the process dies in between
        // the alarm may repeat after restart (harmless) instead of being lost
        // and suppressed forever (previous behaviour).
        if (shouldFire) {
            try {
                AlarmTrigger.fire(ctx, count, channel.target, channel.displayName)
            } catch (_: Exception) {
            }
            channel.alarmed = true
        }
        Prefs.updateChannel(ctx, channel)
        // Notify after persisting so listeners reading Prefs see fresh data.
        listeners.forEach { try { it.onCount(chatId, count) } catch (_: Exception) {} }
    }
}
