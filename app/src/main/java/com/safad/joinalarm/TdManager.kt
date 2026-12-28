package com.safad.joinalarm

import android.content.Context
import android.os.Build
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File

object TdManager {
    interface Listener {
        fun onStatus(text: String)
        fun onCount(count: Int)
        fun onChats(chats: List<Pair<Long, String>>) {}
        fun onAuthState(stateName: String, ready: Boolean) {}
        fun onChannelResolved(success: Boolean) {}
    }

    @Volatile var listener: Listener? = null
    @Volatile var ready: Boolean = false
        private set
    @Volatile var authStateName: String = "not started"
        private set

    private var client: Client? = null
    private var appContext: Context? = null

    private fun status(text: String) {
        listener?.onStatus(text)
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
                if (update.chatId == Prefs.chatId(ctx)) {
                    onCount(update.pendingJoinRequests?.totalCount ?: 0)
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
        listener?.onAuthState(authStateName, ready)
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

    fun resolveChannel(ctx: Context) {
        start(ctx)
        if (!ready) {
            status("Not logged in yet")
            return
        }
        val input = Prefs.channel(ctx).trim()
        if (input.isBlank()) {
            status("Enter @username or chat ID")
            return
        }
        val numeric = input.toLongOrNull()
        if (numeric != null) {
            Prefs.setChatId(ctx, numeric)
            Prefs.setAlarmed(ctx, false)
            status("Chat ID saved: $numeric. Checking...")
            listener?.onChannelResolved(true)
            loadChats { checkNow() }
            return
        }
        val username = input.substringAfterLast("/").removePrefix("@")
        status("Resolving @$username...")
        send(TdApi.SearchPublicChat(username)) { result ->
            when (result) {
                is TdApi.Chat -> {
                    Prefs.setChatId(ctx, result.id)
                    Prefs.setChatTitle(ctx, result.title)
                    Prefs.setAlarmed(ctx, false)
                    status("Channel: ${result.title}\nid=${result.id}\nChecking...")
                    listener?.onChannelResolved(true)
                    result.pendingJoinRequests?.let { onCount(it.totalCount) }
                    checkNow()
                }
                is TdApi.Error -> {
                    status("Resolve failed ${result.code}: ${result.message}")
                    listener?.onChannelResolved(false)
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
                                        listener?.onChats(sorted)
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

    fun checkNow() {
        val ctx = appContext ?: return
        if (!ready) {
            status("Not logged in yet")
            return
        }
        val chatId = Prefs.chatId(ctx)
        if (chatId == 0L) {
            if (Prefs.channel(ctx).isNotBlank()) {
                resolveChannel(ctx)
            } else {
                status("Set channel first")
            }
            return
        }
        send(TdApi.GetChatJoinRequests(chatId, "", "", null, 1)) { result ->
            when (result) {
                is TdApi.ChatJoinRequests -> onCount(result.totalCount)
                is TdApi.Error -> status("Check failed ${result.code}: ${result.message}")
            }
        }
    }

    private fun onCount(count: Int) {
        val ctx = appContext ?: return
        Prefs.setLastCount(ctx, count)
        Prefs.setLastCheckedAt(ctx, System.currentTimeMillis())
        listener?.onCount(count)
        val target = Prefs.target(ctx)
        if (count >= target && !Prefs.alarmed(ctx)) {
            Prefs.setAlarmed(ctx, true)
            AlarmTrigger.fire(ctx, count)
        }
        if (count < target && Prefs.alarmed(ctx)) {
            Prefs.setAlarmed(ctx, false)
        }
    }
}
