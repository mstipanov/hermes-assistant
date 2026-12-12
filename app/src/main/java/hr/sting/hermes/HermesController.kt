package hr.sting.hermes

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import hr.sting.hermes.data.ApiError
import hr.sting.hermes.data.AppSettings
import hr.sting.hermes.data.ApprovalPrompt
import hr.sting.hermes.data.BootstrapBundle
import hr.sting.hermes.data.BootstrapPlan
import hr.sting.hermes.data.ChatMessage
import hr.sting.hermes.data.ClarifyPrompt
import hr.sting.hermes.data.DeviceActionPrompt
import hr.sting.hermes.data.GatewayEvent
import hr.sting.hermes.data.GatewayRequest
import hr.sting.hermes.data.AttachmentKind
import hr.sting.hermes.data.FileTransfer
import hr.sting.hermes.data.FileTransferState
import hr.sting.hermes.data.HermesJson
import hr.sting.hermes.data.HermesRest
import hr.sting.hermes.data.HermesRpc
import hr.sting.hermes.data.HermesUiState
import hr.sting.hermes.data.LinkState
import hr.sting.hermes.data.MessageOrigin
import hr.sting.hermes.data.MessageRole
import hr.sting.hermes.data.PendingAttachment
import hr.sting.hermes.data.PermissionPrompt
import hr.sting.hermes.data.PermissionRequestEvent
import hr.sting.hermes.data.QueuedMessage
import hr.sting.hermes.data.SessionRow
import hr.sting.hermes.data.ThreadReturn
import hr.sting.hermes.data.ThreadState
import hr.sting.hermes.data.UpdateChannel
import hr.sting.hermes.data.drawerBackTarget
import hr.sting.hermes.data.listToReturnTo
import hr.sting.hermes.data.ENGINE_OPENCODE
import hr.sting.hermes.data.JOB_MARKER
import hr.sting.hermes.data.JOB_SEPARATOR
import hr.sting.hermes.data.groupJobs
import hr.sting.hermes.data.RpcError
import hr.sting.hermes.data.SettingsStore
import hr.sting.hermes.data.arr
import hr.sting.hermes.data.bool
import hr.sting.hermes.data.double
import hr.sting.hermes.data.int
import hr.sting.hermes.data.jsonObject
import hr.sting.hermes.data.long
import hr.sting.hermes.data.obj
import hr.sting.hermes.data.objects
import hr.sting.hermes.data.str
import hr.sting.hermes.data.strOrNull
import hr.sting.hermes.data.toClarifyQuestion
import hr.sting.hermes.data.toChatMessage
import hr.sting.hermes.data.toHistoryMessage
import hr.sting.hermes.data.mergeHistory
import hr.sting.hermes.data.openCodeConsoleUrl
import hr.sting.hermes.data.toSessionRow
import hr.sting.hermes.data.withLastMessages
import hr.sting.hermes.data.withTitle
import hr.sting.hermes.device.ActionPolicy
import hr.sting.hermes.device.DeviceActionCatalog
import hr.sting.hermes.device.DeviceActions
import hr.sting.hermes.device.FileInbox
import hr.sting.hermes.device.FileNotifier
import hr.sting.hermes.device.IncomingFile
import hr.sting.hermes.device.JobNotifier
import hr.sting.hermes.device.SystemPermissions
import hr.sting.hermes.voice.AudioRecorder
import androidx.core.content.ContextCompat
import hr.sting.hermes.voice.AndroidSttRecognizer
import hr.sting.hermes.R
import hr.sting.hermes.voice.HermesService
import hr.sting.hermes.voice.LiveStt
import hr.sting.hermes.voice.AndroidTtsPlayer
import hr.sting.hermes.voice.SpeechText
import hr.sting.hermes.voice.TtsAudio
import hr.sting.hermes.voice.TtsPlayer
import hr.sting.hermes.voice.VoiceDiagnostics
import hr.sting.hermes.voice.WakeWordDetector
import hr.sting.hermes.util.AppLog
import hr.sting.hermes.util.PromptLog
import hr.sting.hermes.util.Updater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLException

/**
 * How many of a job thread's newest messages are read for its status. The wrapper writes its
 * `[hermes-job status: …]` turn itself, and the model's reply follows it, so the token usually
 * sits one message above the newest one.
 */
private const val RECENT_JOB_MESSAGES = 4

class HermesController(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settingsStore = SettingsStore.shared(app)
    private val recorder = AudioRecorder(app)
    private val tts = TtsPlayer(app)
    private val androidTts = AndroidTtsPlayer(app)
    private val androidStt = AndroidSttRecognizer(app)

    private val _ui = MutableStateFlow(
        run {
            val saved = settingsStore.current
            HermesUiState(
                settings = saved,
                configured = saved.isConfigured && saved.hasCompletedOnboarding,
                showOnboarding = !(saved.isConfigured && saved.hasCompletedOnboarding),
                account = saved.username,
            )
        },
    )
    val ui: StateFlow<HermesUiState> = _ui.asStateFlow()

    private var rest: HermesRest? = null
    private var rpc: HermesRpc? = null
    private var connectJob: Job? = null
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)

    /** Wakes the connect retry loop as soon as Android brings a network back. */
    private val networkSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val collectors = mutableListOf<Job>()
    private var sessionsLoaded = false
    private var wasReady = false
    private var sessionsRefreshJob: Job? = null
    /** Periodic [loadSessions] while the link is up, so a parked job is noticed off-screen. */
    private var jobPollJob: Job? = null
    /** Last DECISION preview already announced, per job session id. */
    private val notifiedDecisions = mutableMapOf<String, String>()
    /**
     * Console URL of every job thread that has been hydrated in this process, keyed by stored id.
     *
     * The transcript is the only place the `hermes-job` wrapper writes the link, and a thread's
     * messages are dropped when it closes — this is what lets the „OpenCode ↗" chip keep working
     * from the drawer afterwards. Published as [HermesUiState.opencodeLinks]; never persisted.
     */
    private val openCodeLinks = mutableMapOf<String, String>()
    /**
     * The newest messages of each `[opencode]` thread, keyed by session id and stamped with the
     * row's message count + activity. The list snapshot's preview is the thread's first message,
     * not its last, so the wrapper's status token needs this tiny REST read; the stamp keeps it
     * to once per marker turn instead of once per poll.
     */
    private data class CachedLastMessages(
        val messageCount: Int,
        val lastActivityAt: Double?,
        val texts: List<String>,
    )
    private val openCodeLastMessages = mutableMapOf<String, CachedLastMessages>()
    /** In-flight [selectSession] switch; starting a new one cancels the old round-trip. */
    private var switchJob: Job? = null
    /** Bumped by every switch so a resume that lands late cannot apply stale session state. */
    private var switchGeneration = 0
    /**
     * The home conversation as it was before a job thread was opened.
     *
     * [closeThread] puts it back verbatim — messages, title, ids, draft, queue and running flag —
     * without a network round-trip, so a look at a job thread never costs the conversation the
     * user was having. Null while no thread is open, and written only once per thread session: a
     * second thread opened from a thread must not overwrite it.
     */
    private var homeSnapshot: HomeSnapshot? = null
    /** In-flight thread load; a newer [openThread] or a [closeThread] cancels it. */
    private var threadJob: Job? = null
    private var voiceJob: Job? = null
    private var ttsStarted = false
    private var turnWatchdogJob: Job? = null
    /** Pending "send the next queued message" after a turn ended. */
    private var drainJob: Job? = null
    /** Monotonic [SystemClock.elapsedRealtime] stamp of the last event/request of the live turn. */
    @Volatile private var lastEventAt = 0L
    private var liveStt: LiveStt? = null
    private val manualTranscript = StringBuilder()
    @Volatile private var manualGoogleActive = false
    @Volatile private var manualFinishing = false
    private var manualRestartJob: Job? = null
    private var manualRestartDelay = 250L
    private var deviceConfirmJob: Job? = null

    /**
     * Set by MainActivity: the controller cannot call
     * `shouldShowRequestPermissionRationale`, and that answer is what decides between
     * "Android will ask now" and "Android blocked it — open the settings".
     */
    var shouldShowRationale: ((String) -> Boolean)? = null

    /** A device action held open while the user grants the permission it needs. */
    private var parkedAction: ParkedAction? = null
    private var permissionTimeoutJob: Job? = null
    private var permissionRequestSeq = 0L

    private data class ParkedAction(
        val frameId: String,
        val params: JsonObject,
        /** Any one of these being granted lets the action run (fine OR coarse location). */
        val gate: List<String>,
    )

    private var autoListenJob: Job? = null
    private var awaitingAutoListen = false
    private var speakThisTurn = false
    private var usingAndroidTts = false
    private var androidTtsFailed = false
    private val turnReply = StringBuilder()
    private val speechBuffer = StringBuilder()
    @Volatile private var ttsSpeaking = false
    @Volatile private var uiMode = "voice"

    init {
        androidStt.listener = object : AndroidSttRecognizer.Listener {
            override fun onPartial(text: String) {
                if (manualGoogleActive) {
                    _ui.update { it.copy(partialTranscript = manualText(text)) }
                    return
                }
                _ui.update { it.copy(partialTranscript = text) }
            }

            override fun onEndOfSpeech() {
                // Start-stop dictation keeps the turn open: the next segment restarts
                // the recognizer, so do not flip to "transcribing" here.
                if (manualGoogleActive) return
                _ui.update { it.copy(voiceState = "transcribing") }
            }

            override fun onFinal(text: String) {
                VoiceDiagnostics.update { it.copy(lastStt = "google: $text") }
                if (manualGoogleActive) {
                    if (text.isNotBlank()) {
                        if (manualTranscript.isNotEmpty()) manualTranscript.append(' ')
                        manualTranscript.append(text.trim())
                        manualRestartDelay = 250L
                    }
                    _ui.update { it.copy(partialTranscript = manualTranscript.toString()) }
                    if (manualFinishing) completeManualGoogle() else scheduleManualRestart()
                    return
                }
                _ui.update { it.copy(partialTranscript = text) }
                sendMessage(text, fromVoice = true)
            }

            override fun onNoSpeech() {
                if (manualGoogleActive) {
                    if (manualFinishing) completeManualGoogle() else scheduleManualRestart()
                    return
                }
                _ui.update {
                    it.copy(
                        voiceState = "idle",
                        partialTranscript = "",
                        notice = app.getString(R.string.did_not_hear),
                    )
                }
            }

            override fun onRecoverableError(message: String) {
                VoiceDiagnostics.update { it.copy(lastStt = "google error: $message") }
                if (manualGoogleActive) {
                    if (manualFinishing) {
                        completeManualGoogle()
                    } else {
                        manualRestartDelay = (manualRestartDelay * 2).coerceAtMost(2_000L)
                        scheduleManualRestart()
                    }
                    return
                }
                _ui.update {
                    it.copy(
                        notice = app.getString(R.string.switching_to_hermes_stt, message),
                        partialTranscript = "",
                    )
                }
                startVoiceServer()
            }

            override fun onFatalError(message: String) {
                VoiceDiagnostics.update { it.copy(lastStt = "google fatal: $message") }
                if (manualGoogleActive) {
                    completeManualGoogle(error = message)
                    return
                }
                _ui.update {
                    it.copy(voiceState = "idle", partialTranscript = "", error = message)
                }
            }
        }
        // Detected once at start and refreshed on every utterance (TtsAudio);
        // the players never change what they say based on it.
        VoiceDiagnostics.update { it.copy(carAudio = TtsAudio.describeCarState(app)) }
        tts.onSpeaking = { speaking ->
            ttsSpeaking = speaking
            _ui.update {
                it.copy(
                    voiceState = when {
                        speaking -> "speaking"
                        it.running -> "thinking"
                        else -> "idle"
                    },
                )
            }
            if (!speaking) maybeAutoListen()
        }
        androidTts.selectVoice(settingsStore.current.androidTtsVoice)
        DeviceActions.speaker = { text -> speakText(text) }
        scope.launch {
            androidTts.voices.collect { voices ->
                _ui.update { it.copy(androidTtsVoices = voices) }
            }
        }
        // The „OpenCode ↗" chip on a job row points at a URL that exists only inside that thread's
        // transcript. Remember it as the thread loads (resume, REST hydration and live turns all
        // publish through `thread`), so the row still links after the thread was closed; a thread
        // that was never opened has no entry, and its chip opens the thread instead.
        scope.launch {
            ui.map { it.thread }.distinctUntilChanged().collect { thread ->
                if (thread == null) return@collect
                val url = openCodeConsoleUrl(thread.messages) ?: return@collect
                if (openCodeLinks[thread.storedId] == url) return@collect
                openCodeLinks[thread.storedId] = url
                _ui.update { it.copy(opencodeLinks = openCodeLinks.toMap()) }
            }
        }
        val settings = settingsStore.current
        watchNetwork()
        watchVoiceSessionService()
        if (settings.isConfigured && settings.hasCompletedOnboarding) {
            connect()
            if (settings.wakeWordEnabled) HermesService.start(app)
        }
    }

    // ── Connection ─────────────────────────────────────────────────────────

    /**
     * Resolves the server, authenticates and opens the gateway. A single failed
     * attempt used to leave the app offline until the user tapped "Connect":
     * right after boot, or right after an app update, Android often starts the
     * process before DNS and the mobile network are up. Transient failures are
     * retried with backoff, and a returning network starts the attempt at once.
     */
    fun connect() {
        connectJob?.cancel()
        connectJob = scope.launch {
            stopRpc()
            sessionsLoaded = false
            wasReady = false
            val settings = settingsStore.current
            _ui.update {
                it.copy(
                    settings = settings,
                    configured = settings.isConfigured,
                    link = LinkState.Connecting,
                    error = null,
                    notice = null,
                )
            }
            var attempt = 0
            while (true) {
                attempt++
                try {
                    AppLog.add("connect: ${settings.serverUrl} (attempt $attempt)")
                    val newRest = HermesRest(app, settings)
                    newRest.ensureAuthenticated()
                    AppLog.add("auth ok")
                    val me = newRest.me()
                    rest = newRest
                    val newRpc = HermesRpc(newRest, app, scope)
                    rpc = newRpc
                    observeRpc(newRpc)
                    newRpc.start()
                    _ui.update {
                        it.copy(
                            account = me.str("user_id").ifBlank { settings.username },
                            showOnboarding = false,
                            configured = true,
                        )
                    }
                    return@launch
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val transient = isTransient(error)
                    val message = if (transient) {
                        app.getString(R.string.connect_failed_network)
                    } else {
                        humanError(error)
                    }
                    AppLog.add(
                        "connect attempt $attempt failed: " +
                            "${humanError(error)} (transient=$transient)",
                    )
                    if (!transient || attempt >= MAX_CONNECT_ATTEMPTS) {
                        _ui.update {
                            it.copy(
                                link = LinkState.Failed(message),
                                error = message,
                                showOnboarding = !it.settings.hasCompletedOnboarding,
                            )
                        }
                        return@launch
                    }
                    _ui.update { it.copy(link = LinkState.Connecting, error = null) }
                    withTimeoutOrNull(retryDelay(attempt)) { networkSignal.first() }
                }
            }
        }
    }

    /**
     * After boot and after an app update the system binds our services while DNS
     * still answers "no address associated with hostname". Retrying for about two
     * minutes covers DNS coming up; afterwards a returning network triggers a new
     * attempt instead of making the user tap "Connect".
     */
    private fun watchNetwork() {
        val manager = connectivity ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkSignal.tryEmit(Unit)
                scope.launch { reconnectIfOffline() }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) {
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    return
                }
                networkSignal.tryEmit(Unit)
                scope.launch { reconnectIfOffline() }
            }
        }
        networkCallback = callback
        runCatching { manager.registerDefaultNetworkCallback(callback) }
            .onFailure { AppLog.add("network callback failed: ${it.message}") }
    }

    private fun reconnectIfOffline() {
        val state = _ui.value
        if (!state.settings.isConfigured || !state.settings.hasCompletedOnboarding) return
        if (state.link is LinkState.Ready || state.link is LinkState.Connecting) return
        if (connectJob?.isActive == true) return
        AppLog.add("network available -> connect")
        connect()
    }

    /** Network/DNS/server hiccups are worth another try; bad credentials are not. */
    private fun isTransient(error: Throwable): Boolean = when (error) {
        is ApiError -> error.code == 0 || error.code == 408 || error.code == 429 || error.code >= 500
        is SSLException -> false
        is IOException -> true
        else -> false
    }

    private fun retryDelay(attempt: Int): Long =
        (1_000L shl (attempt - 1).coerceIn(0, 4)).coerceAtMost(15_000L)

    private fun observeRpc(client: HermesRpc) {
        collectors.forEach { it.cancel() }
        collectors.clear()
        collectors += scope.launch {
            client.state.collect { link ->
                _ui.update { it.copy(link = link) }
                if (link is LinkState.Ready) {
                    // A job parks on its own session, where nothing here is watching events:
                    // the list has to be polled while the link is up (see startJobPoll).
                    startJobPoll()
                    if (!wasReady) {
                        wasReady = true
                        onReady()
                    }
                } else {
                    wasReady = false
                    stopJobPoll()
                }
            }
        }
        collectors += scope.launch {
            client.events.collect { handleEvent(it) }
        }
        collectors += scope.launch {
            client.requests.collect { handleRequest(it) }
        }
    }

    private suspend fun onReady() {
        AppLog.add("session ready")
        if (!sessionsLoaded) {
            sessionsLoaded = true
            loadSessions()
            openInitialSession()
        } else {
            refreshCurrentSession()
        }
        // A reconnect hands out new runtime ids; re-open the thread so a message typed in it does
        // not hit a session the dashboard forgot. Only the thread is reloaded into the thread.
        reloadThreadIfOpen()
    }

    /** Re-open the job thread on screen after a (re)connect; no-op when none is open. */
    private fun reloadThreadIfOpen() {
        val thread = _ui.value.thread ?: return
        if (rpc?.isReady() != true) return
        threadJob?.cancel()
        val generation = ++switchGeneration
        threadJob = scope.launch {
            resumeSession(thread.storedId, generation = generation, intoThread = true)
        }
    }

    private fun stopRpc() {
        collectors.forEach { it.cancel() }
        collectors.clear()
        stopJobPoll()
        deviceConfirmJob?.cancel()
        deviceConfirmJob = null
        permissionTimeoutJob?.cancel()
        permissionTimeoutJob = null
        parkedAction = null
        rpc?.stop()
        rpc = null
        _ui.update { it.copy(deviceConfirm = null, permissionPrompt = null, permissionRequest = null) }
    }

    fun disconnect() {
        stopRpc()
        _ui.update { it.copy(link = LinkState.Idle) }
    }

    // ── Sessions ──────────────────────────────────────────────────────────

    private suspend fun loadSessions() {
        val client = rpc ?: return
        runCatching {
            // One clock read for the whole list: it decides which job rows still look running.
            val now = System.currentTimeMillis() / 1000.0
            // include_hidden: job runs (oneshot/kanban) are on the gateway's internal deny-list,
            // and the app shows them in their own "Zadaci" group instead of the chat list.
            val rows = client.call("session.list", jsonObject("limit" to 60, "include_hidden" to true))
                .objects("sessions")
                .map { it.toSessionRow(now) }
                // The app no longer shares conversations with the Telegram bot: its
                // sessions live in a separate world and are not offered here.
                .filter { !it.source.equals("telegram", ignoreCase = true) }
            // An [opencode] thread speaks only through its marker messages; read its newest few so
            // the wrapper's status token wins and a silent-but-alive run stays „radi".
            rows.map { row ->
                if (row.engine != ENGINE_OPENCODE) row
                else recentMessageTexts(row)?.let { row.withLastMessages(it, now) } ?: row
            }
        }.onSuccess { rows ->
            _ui.update {
                it.copy(
                    sessions = rows.filter { row -> !row.isJob },
                    jobs = groupJobs(rows),
                )
            }
            notifyParkedJobs(rows)
        }
    }

    /**
     * The newest few messages of an `[opencode]` thread, oldest first.
     *
     * A hydrated thread already has them, so that wins. Otherwise one `limit=4` REST page gives
     * them; a successful answer is cached per (message_count, activity) so a 60-second poll does
     * not re-read unchanged threads. A failed read is left uncached, so the next poll retries it.
     */
    private suspend fun recentMessageTexts(row: SessionRow): List<String>? {
        val hydrated = _ui.value.thread
            ?.takeIf { it.storedId == row.id }
            ?.messages
            ?.takeLast(RECENT_JOB_MESSAGES)
            ?.map { it.text }
            ?.filter { it.isNotBlank() }
            ?.takeIf { it.isNotEmpty() }
        if (hydrated != null) return hydrated

        val cached = openCodeLastMessages[row.id]
        if (cached != null &&
            cached.messageCount == row.messageCount &&
            cached.lastActivityAt == row.lastActivityAt
        ) {
            return cached.texts
        }
        val rest = rest ?: return null
        val texts = runCatching {
            rest.sessionMessages(row.id, limit = RECENT_JOB_MESSAGES, offset = 0, latest = true)
                .objects("messages")
                .mapNotNull { it.toHistoryMessage() }
                .takeLast(RECENT_JOB_MESSAGES)
                .map { it.text }
                .filter { it.isNotBlank() }
        }.getOrNull()
        if (texts != null) {
            openCodeLastMessages[row.id] = CachedLastMessages(row.messageCount, row.lastActivityAt, texts)
        }
        return texts?.takeIf { it.isNotEmpty() }
    }

    /**
     * Announce every job that is parked on a question, once per distinct preview.
     *
     * Jobs run headless on the server, so the phone never sees the turn stop at a DECISION
     * unless it goes looking. The whole preview doubles as the question's identity: a preview
     * that differs from the last one announced is a new question, the same preview is not.
     */
    private fun notifyParkedJobs(rows: List<SessionRow>) {
        val parked = rows.filter { it.needsDecision }
        // An answered job stops parking; forget it so its next question announces again.
        notifiedDecisions.keys.retainAll(parked.map { it.id }.toSet())
        parked.forEach { row ->
            // The marker message is where an [opencode] question lives; its preview is the opening
            // prompt and never changes, so it cannot identify one question from the next.
            val source = row.lastMessageText ?: row.preview
            if (notifiedDecisions[row.id] == source) return@forEach
            notifiedDecisions[row.id] = source
            JobNotifier.notify(app, row.id, row.title, decisionText(source))
        }
    }

    /** The question itself, without the DECISION marker the app matches on. */
    private fun decisionText(preview: String): String =
        preview.lineSequence()
            .firstOrNull { line -> line.contains("DECISION:") }
            .orEmpty()
            .substringAfter("DECISION:")
            .trim()

    /**
     * Refresh the session list every [JOB_POLL_INTERVAL_MS] while the link is Ready.
     *
     * The dashboard only pushes `sessions.changed` for turns this process is attached to; a
     * job that parks on its own session is invisible otherwise. Nothing is polled while the
     * link is down, and the loop is cancelled the moment it drops.
     */
    private fun startJobPoll() {
        if (jobPollJob?.isActive == true) return
        jobPollJob = scope.launch {
            while (isActive) {
                delay(JOB_POLL_INTERVAL_MS)
                if (rpc?.isReady() != true) continue
                loadSessions()
            }
        }
    }

    private fun stopJobPoll() {
        jobPollJob?.cancel()
        jobPollJob = null
    }

    private suspend fun openInitialSession() {
        val state = _ui.value
        if (state.currentRuntimeId != null) {
            refreshCurrentSession()
            return
        }
        // Debug builds never continue a conversation: the emulator app talks to the same gateway
        // as the phone, so a resumed chat swallows whatever a test types or dictates. Guarded by
        // BuildConfig.DEBUG, so a release build resumes the last session exactly as before.
        if (startsTestSession()) {
            createTestSession()
            return
        }
        val last = state.settings.lastSessionId
        if (!last.isNullOrBlank()) {
            val resumed = resumeSession(last, keepOnFailure = false)
            if (resumed) return
        }
        createSession()
    }

    /**
     * True when this launch must open its own test conversation: a debug build with the
     * „Svaki test u novu sesiju" switch on, which is the debug default. Never true in release.
     */
    private fun startsTestSession(): Boolean =
        BuildConfig.DEBUG && _ui.value.settings.testSessionOnLaunch

    /**
     * Open the throwaway conversation a debug launch starts in, titled `Test · <date> <time>`.
     *
     * The title is how a test session is told apart from a real chat in the session list, and
     * how a stray message is recognised afterwards; otherwise it is an ordinary mobile session,
     * so typing, dictation, approvals and device actions all behave as in any conversation.
     */
    private suspend fun createTestSession() {
        val title = app.getString(
            R.string.test_session_title,
            LocalDateTime.now().format(TEST_SESSION_STAMP),
        )
        AppLog.add("debug launch: new test session \"$title\"")
        createSession(title)
    }

    private suspend fun refreshCurrentSession() {
        val client = rpc ?: return
        // Prefer the DURABLE stored id: a runtime id dies when the dashboard
        // process restarts, and resuming it then fails with "session not found".
        val stored = _ui.value.currentStoredId
        val runtime = _ui.value.currentRuntimeId
        val target = stored ?: runtime ?: return
        AppLog.add("refresh session target=$target (stored=${stored != null})")
        val result = runCatching {
            client.call(
                "session.resume",
                jsonObject(
                    "session_id" to target,
                    "lazy" to false,
                    "omit_messages" to false,
                    "inline_images" to false,
                ),
            )
        }
        result.onSuccess { fresh ->
            applySession(
                result = fresh,
                fallbackStoredId = stored,
                fallbackTitle = _ui.value.title,
            )
        }.onFailure { error ->
            if (isSessionNotFound(error)) {
                AppLog.add("stale session, recovering")
                recoverSession()
            } else {
                _ui.update { it.copy(error = humanError(error)) }
            }
        }
    }

    /** Older Hermes builds reject the optional voice flag (strict params model). */
    private fun isUnknownVoiceParam(error: Throwable): Boolean {
        val message = (error.message ?: "").lowercase()
        return message.contains("voice") && message.contains("extra inputs")
    }

    private fun isSessionNotFound(error: Throwable): Boolean {
        val message = (error.message ?: "").lowercase()
        return message.contains("session not found") || message.contains("no such session") ||
            message.contains("unknown session")
    }

    /** Rebuild from the durable stored id (or create a fresh session) after a dashboard restart. */
    private suspend fun recoverSession() {
        val client = rpc ?: return
        val state = _ui.value
        val stored = state.currentStoredId
        if (state.currentRuntimeId != null) {
            runCatching {
                client.call("session.close", jsonObject("session_id" to state.currentRuntimeId))
            }
        }
        _ui.update {
            it.copy(
                currentRuntimeId = null,
                currentStoredId = null,
                homeMessages = emptyList(),
                homeHistoryLoaded = 0,
                homeHasMore = false,
                homeLoadingOlder = false,
                homeHistoryFailed = false,
                running = false,
                approval = null,
                clarify = null,
                error = null,
            )
        }
        if (stored != null && resumeSession(stored, keepOnFailure = false)) return
        createSession()
    }

    /**
     * Resume a session by its durable stored id.
     *
     * A session the app is NOT already showing is resumed lazily: `lazy` + `defer_history` keep the
     * gateway on the tip of the transcript, so a job thread whose full transcript is over the
     * gateway's `sessions.max_resume_messages` guard still opens instead of failing with "session too
     * large". The session the app is already showing keeps the eager resume, so a normal chat loads
     * whole. If the gateway refuses even the lazy read, one tip-only retry (`omit_messages`) opens the
     * view and says older messages are not loaded.
     *
     * [generation] stamps a switch started by [selectSession]: when a newer switch has bumped
     * [switchGeneration], the result of this round-trip is dropped instead of overwriting the
     * session the user is actually looking at. [previous] is the state [selectSession] cleared to
     * start the switch; a failed resume puts it back, because an empty chat with an error banner is
     * a dead screen.
     *
     * [intoThread] resumes into [HermesUiState.thread] instead of the home conversation (see
     * [openThread]): the home ids, messages and draft stay untouched, a failure shows on the thread
     * screen, and the stored last-session id is never changed by looking at a thread.
     */
    private suspend fun resumeSession(
        storedId: String,
        keepOnFailure: Boolean = true,
        generation: Int? = null,
        previous: HermesUiState? = null,
        intoThread: Boolean = false,
    ): Boolean {
        val client = rpc
        if (client == null) {
            // Nothing to resume with: put the cleared session back instead of leaving the chat empty.
            if (intoThread) {
                failThread(app.getString(R.string.not_connected_check_settings))
            } else {
                previous?.let { restoreSession(it) }
            }
            return false
        }
        // A session the app is already showing keeps the eager resume; anything else opens on the
        // tip. [previous] is the state before selectSession() cleared the ids, so the comparison is
        // against the session that was actually on screen. A thread is never that session.
        val lazy = intoThread || storedId != (previous?.currentStoredId ?: _ui.value.currentStoredId)
        AppLog.add("resume $storedId (lazy=$lazy, thread=$intoThread)")
        var result = runCatching { client.call("session.resume", resumeParams(storedId, lazy, omit = false)) }
        val refusal = result.exceptionOrNull()
        if (refusal != null && refusal !is CancellationException && isTranscriptTooLarge(refusal)) {
            AppLog.add("resume $storedId refused as too large, retrying tip-only")
            result = runCatching { client.call("session.resume", resumeParams(storedId, lazy = true, omit = true)) }
        }
        var applied = false
        result.fold(
            onSuccess = { fresh ->
                if (isStaleSwitch(generation)) {
                    AppLog.add("resume $storedId ignored: superseded by a newer switch")
                    return@fold
                }
                // A lazy resume (and the tip-only retry) deliberately ships no transcript: the
                // gateway only acknowledges the session. The stored messages are paged over REST
                // and merged in before the screen is called ready, so a thread is never "empty".
                val hydrating = needsHistory(fresh)
                if (intoThread) {
                    applyThread(fresh, storedId, hydrating = hydrating)
                } else {
                    // The row may be a conversation or a job thread; both lists carry the title.
                    val state = _ui.value
                    val row = state.sessions.firstOrNull { item -> item.id == storedId }
                        ?: state.jobs.asSequence()
                            .flatMap { job -> job.threads.asSequence() }
                            .firstOrNull { item -> item.id == storedId }
                    applySession(fresh, fallbackStoredId = storedId, fallbackTitle = row?.title)
                }
                if (hydrating) {
                    AppLog.add("resume $storedId has no transcript, hydrating over REST")
                    hydrateHistory(storedId, intoThread)
                }
                applied = true
            },
            onFailure = { error ->
                // runCatching also catches cancellation; a newer switch cancelling this one
                // must not surface as a resume failure.
                if (error is CancellationException) throw error
                if (isStaleSwitch(generation)) {
                    AppLog.add("resume $storedId dropped: superseded by a newer switch")
                    return@fold
                }
                val message = humanError(error)
                AppLog.add("resume failed: $message")
                if (intoThread) {
                    failThread(message)
                } else if (!keepOnFailure) {
                    settingsStore.update { it.copy(lastSessionId = null) }
                } else {
                    if (previous != null) restoreSession(previous)
                    _ui.update { it.copy(error = null, notice = message) }
                }
            },
        )
        return applied
    }

    /** The `session.resume` params: [lazy] loads the tip only, [omit] leaves the transcript out of the reply. */
    private fun resumeParams(storedId: String, lazy: Boolean, omit: Boolean): JsonObject = jsonObject(
        "session_id" to storedId,
        "lazy" to lazy,
        "defer_history" to lazy,
        "omit_messages" to omit,
        "inline_images" to false,
    )

    /**
     * The gateway's transcript guard: `sessions.max_resume_messages` (error 4130) refuses a resume
     * whose stored transcript is too big to reload in one read. Older builds only say so in words.
     */
    private fun isTranscriptTooLarge(error: Throwable): Boolean {
        if (error is RpcError && error.code == RESUME_TOO_LARGE_CODE) return true
        val message = (error.message ?: "").lowercase()
        return message.contains("too large") || message.contains("max_resume_messages") ||
            message.contains("too long to reload")
    }

    /** Put back the session [selectSession] cleared for a switch that failed. */
    private fun restoreSession(before: HermesUiState) {
        _ui.update {
            it.copy(
                currentRuntimeId = before.currentRuntimeId,
                currentStoredId = before.currentStoredId,
                title = before.title,
                model = before.model,
                homeMessages = before.homeMessages,
                homeHistoryLoaded = before.homeHistoryLoaded,
                homeHasMore = before.homeHasMore,
                homeLoadingOlder = false,
                homeHistoryFailed = before.homeHistoryFailed,
                running = before.running,
            )
        }
    }

    private fun isStaleSwitch(generation: Int?): Boolean =
        generation != null && generation != switchGeneration

    /**
     * Create a session and make it the home conversation.
     *
     * [title] is the session's gateway title; the ordinary „Novi razgovor" passes none, which is
     * exactly the request this method always sent. Debug launches pass the `Test · <date>` title
     * (see [createTestSession]) so a test conversation is recognisable in the session list.
     */
    private suspend fun createSession(title: String? = null) {
        val client = rpc ?: return
        AppLog.add("create session" + if (title != null) " \"$title\"" else "")
        try {
            val result = client.call(
                "session.create",
                jsonObject(
                    "source" to "mobile",
                    // jsonObject drops a null value, so this is absent for a plain new chat.
                    "title" to title,
                ),
            )
            applySession(result, fallbackTitle = title)
            AppLog.add("create session -> ${result.str("session_id")}")
            _ui.update { it.copy(link = LinkState.Ready, error = null) }
        } catch (error: Exception) {
            AppLog.add("create session failed: ${humanError(error)}")
            _ui.update { it.copy(error = humanError(error), running = false) }
        }
    }

    private fun applySession(
        result: JsonObject,
        fallbackStoredId: String? = null,
        fallbackTitle: String? = null,
    ) {
        val runtimeId = result.str("session_id")
        val storedId = result.strOrNull("stored_session_id")
            ?: result.strOrNull("session_key")
            ?: fallbackStoredId
        val info = result.obj("info") ?: JsonObject(emptyMap())
        val messages = transcriptOf(result)
        val title = info.str("title").ifBlank {
            fallbackTitle?.takeIf { it.isNotBlank() } ?: app.getString(R.string.new_chat)
        }
        val model = info.str("model")
        val running = info.bool("running") || result.bool("running")
        _ui.update {
            it.copy(
                currentRuntimeId = runtimeId,
                currentStoredId = storedId,
                title = title,
                model = model,
                homeMessages = messages,
                // A newly applied conversation starts with whatever its resume carried; the REST
                // pages of this one are not the previous conversation's.
                homeHistoryLoaded = 0,
                homeHasMore = false,
                homeLoadingOlder = false,
                homeHistoryFailed = false,
                running = running,
                error = null,
                approval = null,
                clarify = null,
            )
        }
        if (!storedId.isNullOrBlank()) {
            settingsStore.update { it.copy(lastSessionId = storedId) }
        }
    }

    /** The transcript a `session.resume`/`session.create` reply carries, as the chat renders it. */
    private fun transcriptOf(result: JsonObject): List<ChatMessage> =
        result.objects("messages")
            .mapNotNull { it.toChatMessage() }
            .filter { message ->
                !(message.role == MessageRole.SYSTEM && message.text.isBlank())
            }

    // ── Transcript hydration and paging (REST) ────────────────────────────

    /**
     * True when the resume reply carries no transcript although the session has one.
     *
     * A lazy resume (`lazy` + `defer_history`) answers with `messages: []` and `hydrating`, the
     * tip-only retry with `messages_omitted`, and a reattached live session can answer with no
     * messages at all while its `message_count` still holds the stored size — in every case the
     * visible transcript has to come from the REST pages.
     */
    private fun needsHistory(reply: JsonObject): Boolean {
        if (reply.objects("messages").isNotEmpty()) return false
        return reply.bool("hydrating") || reply.bool("messages_omitted") || reply.int("message_count") > 0
    }

    /** One REST page of a stored transcript, mapped onto the chat model, plus the raw row count. */
    private data class HistoryPage(val messages: List<ChatMessage>, val returned: Int)

    /**
     * Read one page of [storedId]'s stored transcript.
     *
     * `order=latest` pages back from the newest message, so [offset] is simply how many of the
     * newest messages the view already has. Rows the chat cannot render (a hidden display kind, an
     * assistant row that only carried tool calls) are dropped here, which is why the raw count —
     * not the mapped size — decides whether another page exists.
     */
    private suspend fun fetchHistoryPage(storedId: String, offset: Int): HistoryPage {
        val rest = rest ?: throw ApiError(0, app.getString(R.string.not_connected_check_settings))
        val reply = rest.sessionMessages(
            sessionId = storedId,
            limit = HISTORY_PAGE_SIZE,
            offset = offset,
            latest = true,
        )
        val rows = reply.objects("messages")
        return HistoryPage(messages = rows.mapNotNull { it.toHistoryMessage() }, returned = rows.size)
    }

    /**
     * Put the newest page of [storedId]'s stored transcript on screen.
     *
     * A lazy resume only acknowledges the session: the gateway hydrates the model history in the
     * background and leaves the visible transcript to the client. This is that client side — one
     * REST page merged over what the live stream already appended, so a turn that lands while the
     * page is in flight can never be doubled. On failure the flag says the transcript did not load,
     * because an empty thread with no explanation is the bug this replaces.
     */
    private suspend fun hydrateHistory(storedId: String, intoThread: Boolean): Boolean {
        val page = try {
            fetchHistoryPage(storedId, offset = 0)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.add("history $storedId failed: ${humanError(error)}")
            _ui.update { state ->
                if (intoThread) {
                    val thread = state.thread ?: return@update state
                    if (thread.storedId != storedId) return@update state
                    state.copy(thread = thread.copy(loading = false, refreshing = false, historyFailed = true))
                } else {
                    if (state.currentStoredId != storedId) return@update state
                    state.copy(homeHistoryFailed = true, homeRefreshing = false)
                }
            }
            return false
        }
        _ui.update { state ->
            if (intoThread) {
                val thread = state.thread ?: return@update state
                if (thread.storedId != storedId) return@update state
                state.copy(
                    thread = thread.copy(
                        messages = mergeHistory(thread.messages, page.messages),
                        // A refresh of an already paged view keeps its place; a first load starts over.
                        historyLoaded = maxOf(thread.historyLoaded, HISTORY_PAGE_SIZE),
                        hasMore = if (thread.historyLoaded > HISTORY_PAGE_SIZE) {
                            thread.hasMore
                        } else {
                            page.returned >= HISTORY_PAGE_SIZE
                        },
                        loading = false,
                        refreshing = false,
                        historyFailed = false,
                    ),
                )
            } else {
                if (state.currentStoredId != storedId) return@update state
                state.copy(
                    homeMessages = mergeHistory(state.homeMessages, page.messages),
                    homeHistoryLoaded = maxOf(state.homeHistoryLoaded, HISTORY_PAGE_SIZE),
                    homeHasMore = if (state.homeHistoryLoaded > HISTORY_PAGE_SIZE) {
                        state.homeHasMore
                    } else {
                        page.returned >= HISTORY_PAGE_SIZE
                    },
                    homeRefreshing = false,
                    homeHistoryFailed = false,
                )
            }
        }
        return true
    }

    /**
     * Fetch the page above the oldest message on screen and prepend it to the conversation on view.
     *
     * Called by the "Učitaj starije" row and by a scroll to the very top; a no-op while a page is
     * already in flight or the transcript is complete, so a fling cannot queue the same page twice.
     */
    fun loadOlderMessages() {
        val state = _ui.value
        val thread = state.thread
        if (thread != null) {
            if (thread.loading || thread.loadingOlder || !thread.hasMore) return
            _ui.update { current ->
                val open = current.thread ?: return@update current
                if (open.storedId != thread.storedId) return@update current
                // A retry puts the row back into its loading state; a second failure sets the
                // honest line again when the page comes back empty-handed.
                current.copy(thread = open.copy(loadingOlder = true, historyFailed = false))
            }
            scope.launch { loadOlderHistory(thread.storedId, intoThread = true, offset = thread.historyLoaded) }
            return
        }
        if (state.homeLoadingOlder || !state.homeHasMore) return
        val storedId = state.currentStoredId ?: return
        _ui.update { it.copy(homeLoadingOlder = true, homeHistoryFailed = false) }
        scope.launch { loadOlderHistory(storedId, intoThread = false, offset = state.homeHistoryLoaded) }
    }

    /** The [loadOlderMessages] round-trip: one page above the loaded ones, merged in front. */
    private suspend fun loadOlderHistory(storedId: String, intoThread: Boolean, offset: Int) {
        val page = try {
            fetchHistoryPage(storedId, offset = offset)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.add("older history $storedId failed: ${humanError(error)}")
            _ui.update { state ->
                if (intoThread) {
                    val thread = state.thread ?: return@update state
                    if (thread.storedId != storedId) return@update state
                    state.copy(thread = thread.copy(loadingOlder = false, historyFailed = true))
                } else {
                    if (state.currentStoredId != storedId) return@update state
                    state.copy(homeLoadingOlder = false, homeHistoryFailed = true)
                }
            }
            return
        }
        _ui.update { state ->
            if (intoThread) {
                val thread = state.thread ?: return@update state
                if (thread.storedId != storedId) return@update state
                state.copy(
                    thread = thread.copy(
                        messages = mergeHistory(thread.messages, page.messages),
                        historyLoaded = offset + HISTORY_PAGE_SIZE,
                        hasMore = page.returned >= HISTORY_PAGE_SIZE,
                        loadingOlder = false,
                        historyFailed = false,
                    ),
                )
            } else {
                if (state.currentStoredId != storedId) return@update state
                state.copy(
                    homeMessages = mergeHistory(state.homeMessages, page.messages),
                    homeHistoryLoaded = offset + HISTORY_PAGE_SIZE,
                    homeHasMore = page.returned >= HISTORY_PAGE_SIZE,
                    homeLoadingOlder = false,
                    homeHistoryFailed = false,
                )
            }
        }
    }

    /**
     * Pull-to-refresh and the failed-transcript row: read the newest page again and merge it in.
     *
     * A refresh is also how a failing REST read is retried — the row says the history did not load,
     * and this is the one gesture that asks again.
     */
    fun refreshTranscript() {
        val state = _ui.value
        val thread = state.thread
        if (thread != null) {
            if (thread.loading || thread.loadingOlder) return
            _ui.update { current ->
                val open = current.thread ?: return@update current
                if (open.storedId != thread.storedId) return@update current
                current.copy(
                    thread = open.copy(loading = open.messages.isEmpty(), refreshing = true),
                )
            }
            threadJob?.cancel()
            threadJob = scope.launch { hydrateHistory(thread.storedId, intoThread = true) }
            return
        }
        val storedId = state.currentStoredId ?: return
        if (state.homeLoadingOlder) return
        _ui.update { it.copy(homeRefreshing = true) }
        scope.launch { hydrateHistory(storedId, intoThread = false) }
    }

    fun newChat() {
        // Leaving a job thread first puts the home conversation back before it is replaced.
        closeThread()
        awaitingAutoListen = false
        autoListenJob?.cancel()
        // Leaving for a fresh session also invalidates a switch still in flight.
        switchJob?.cancel()
        switchGeneration++
        // Queued text belongs to the conversation it was typed in and must never be posted into a different one.
        _ui.update { it.copy(queued = emptyList()) }
        // Abandoning the conversation must also stop the server turn; otherwise it
        // keeps running (and spending tokens) in a session nobody is looking at.
        if (_ui.value.running) interrupt()
        stopVoice()
        stopTts()
        scope.launch {
            _ui.update {
                it.copy(
                    currentRuntimeId = null,
                    currentStoredId = null,
                    title = app.getString(R.string.new_chat),
                    homeMessages = emptyList(),
                    homeHistoryLoaded = 0,
                    homeHasMore = false,
                    homeLoadingOlder = false,
                    homeHistoryFailed = false,
                    running = false,
                    approval = null,
                    clarify = null,
                    error = null,
                )
            }
            createSession()
        }
    }

    /**
     * Start another thread inside an existing job.
     *
     * A thread is an ordinary mobile session whose title is "⚙ <job> · <thread>": the marker is
     * the only thing that keeps it grouped under its job, and every thread is its own session so
     * the phone conversation stays free while the job works. The session is created and selected
     * the same way [newChat] does it, and the list is refreshed so the job appears at once.
     */
    fun createJobThread(jobName: String, threadName: String) {
        val job = jobName.trim()
        val thread = threadName.trim()
        if (job.isEmpty() || thread.isEmpty()) return
        val title = JOB_MARKER + job + JOB_SEPARATOR + thread
        // The new thread is created as the home conversation, so any open thread goes first.
        closeThread()
        awaitingAutoListen = false
        autoListenJob?.cancel()
        // Leaving the current conversation: the same cleanup as newChat().
        switchJob?.cancel()
        switchGeneration++
        _ui.update { it.copy(queued = emptyList()) }
        if (_ui.value.running) interrupt()
        stopVoice()
        stopTts()
        scope.launch {
            _ui.update {
                it.copy(
                    currentRuntimeId = null,
                    currentStoredId = null,
                    title = title,
                    homeMessages = emptyList(),
                    running = false,
                    approval = null,
                    clarify = null,
                    error = null,
                )
            }
            val client = rpc ?: return@launch
            AppLog.add("create job thread: $title")
            try {
                // No cwd: session.list does not carry one, so the app has none to copy from the
                // job's other threads; the server keeps its own default working directory.
                val result = client.call(
                    "session.create",
                    jsonObject(
                        "source" to "mobile",
                        "title" to title,
                    ),
                )
                applySession(result, fallbackTitle = title)
                AppLog.add("create job thread -> ${result.str("session_id")}")
                _ui.update { it.copy(link = LinkState.Ready, error = null) }
                loadSessions()
            } catch (error: Exception) {
                AppLog.add("create job thread failed: ${humanError(error)}")
                _ui.update { it.copy(error = humanError(error), running = false) }
            }
        }
    }

    fun selectSession(storedId: String, fromDrawer: Boolean = false) {
        // A switch replaces the home conversation, so an open thread is closed first.
        closeThread()
        awaitingAutoListen = false
        autoListenJob?.cancel()
        // Queued text belongs to the conversation it was typed in and must never be posted into a different one.
        // A session picked in the drawer keeps that drawer behind the chat: back reveals it once
        // more before the next press leaves the chat.
        _ui.update {
            it.copy(
                queued = emptyList(),
                drawerOpen = false,
                sessionFromDrawer = fromDrawer,
                jobFromDrawer = false,
            )
        }
        // Leaving the conversation must also stop the server turn (see newChat()); otherwise
        // the abandoned turn keeps running and spending tokens in a session nobody watches.
        if (_ui.value.running) interrupt()
        stopVoice()
        stopTts()
        // A newer tap wins: cancel the previous round-trip and invalidate its result.
        switchJob?.cancel()
        val generation = ++switchGeneration
        // Snapshot BEFORE the clear below: a resume that fails puts this session back (see resumeSession).
        val previous = _ui.value
        // Drop the old ids BEFORE the round-trip, so nothing sent while the resume is in
        // flight can be submitted to the session being left behind.
        _ui.update {
            it.copy(
                currentRuntimeId = null,
                currentStoredId = null,
                error = null,
                homeMessages = emptyList(),
                homeHistoryLoaded = 0,
                homeHasMore = false,
                homeLoadingOlder = false,
                homeHistoryFailed = false,
                running = false,
            )
        }
        switchJob = scope.launch {
            resumeSession(storedId, generation = generation, previous = previous)
        }
    }

    fun deleteSession(storedId: String) {
        val client = rpc ?: return
        scope.launch {
            runCatching { client.call("session.delete", jsonObject("session_id" to storedId)) }
            if (_ui.value.thread?.storedId == storedId) closeThread()
            if (_ui.value.currentStoredId == storedId) {
                newChat()
            }
            loadSessions()
        }
    }

    /**
     * Rename a conversation, by its stored id — the durable id `session.delete` also takes, never a
     * runtime id: a runtime id dies with the connection while the stored id is what the sheet lists.
     *
     * The gateway answers `{"pending": bool, "title": "<applied title>"}`. A queued title is still
     * the title the user asked for, so it goes on screen at once (a session with no stored row yet
     * queues it and applies it after the first turn). The row and, when this is the conversation on
     * screen, the chat header change locally, so nothing waits for the next `session.list`. A
     * refusal leaves the old title alone and surfaces like every other RPC error.
     */
    fun renameSession(storedId: String, newTitle: String) {
        val title = newTitle.trim()
        // The dialog already keeps Save off a blank or unchanged title; refuse here too so no
        // caller can wipe a name by accident.
        if (storedId.isBlank() || title.isEmpty()) return
        val client = rpc
        if (client == null) {
            _ui.update { it.copy(error = app.getString(R.string.not_connected_check_settings)) }
            return
        }
        scope.launch {
            runCatching { renameOnGateway(client, storedId, title) }
                .onSuccess { applied ->
                    AppLog.add("rename $storedId -> $applied")
                    applySessionTitle(storedId, applied)
                }
                .onFailure { error ->
                    // runCatching swallows cancellation; a cancelled rename is not a failure to show.
                    if (error is CancellationException) throw error
                    AppLog.add("rename $storedId failed: ${humanError(error)}")
                    _ui.update { it.copy(error = humanError(error)) }
                }
        }
    }

    /**
     * Send `session.title` and return the title the gateway applied.
     *
     * The call carries the stored id the sheet shows — the id `session.delete` takes. The gateway's
     * session-scoped handlers, though, resolve `session_id` against the LIVE runtime sessions
     * (`_sess_nowait` in `session_registry`), and a stored id is a DB key, not a registry key: a
     * conversation that is not open answers 4001 "session not found". On that refusal the app
     * attaches the session the same way opening it does and retries with the runtime id the resume
     * hands back; `lazy` + `omit_messages` keep the transcript on the server, so the extra round
     * trip is one lookup. The runtime is left live — the gateway parks and reaps a detached one,
     * and closing it could tear down a session another client (the Mac's terminal, the desktop app)
     * is using.
     */
    private suspend fun renameOnGateway(client: HermesRpc, storedId: String, title: String): String {
        val attempt = runCatching { client.call("session.title", titleParams(storedId, title)) }
        val refusal = attempt.exceptionOrNull()
        if (refusal == null) return attempt.getOrThrow().str("title").ifBlank { title }
        if (refusal is CancellationException) throw refusal
        if (!isSessionNotFound(refusal)) throw refusal
        val resumed = client.call("session.resume", resumeParams(storedId, lazy = true, omit = true))
        val runtimeId = resumed.str("session_id")
        if (runtimeId.isBlank()) throw refusal
        AppLog.add("rename: attached $storedId as $runtimeId")
        return client.call("session.title", titleParams(runtimeId, title)).str("title").ifBlank { title }
    }

    private fun titleParams(sessionId: String, title: String): JsonObject =
        jsonObject("session_id" to sessionId, "title" to title)

    /**
     * Put [title] on [storedId]'s row in the sheet, and on the chat header when that row is the
     * conversation on screen. Job threads are not renamed from the app (their `⚙ <job> · <thread>`
     * title is parsed back into the job grouping), so no grouping has to be rebuilt here — the
     * marker is re-read anyway, so a title that gains one lands in the right bucket.
     */
    private fun applySessionTitle(storedId: String, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        _ui.update { current ->
            val thread = current.thread
            current.copy(
                sessions = current.sessions.map { row ->
                    if (row.id == storedId) row.withTitle(clean) else row
                },
                title = if (current.currentStoredId == storedId) clean else current.title,
                thread = if (thread != null && thread.storedId == storedId) {
                    thread.copy(title = clean)
                } else {
                    thread
                },
            )
        }
    }

    // ── Job threads ───────────────────────────────────────────────────────

    /**
     * True while a job thread is open over the home conversation.
     *
     * The home session keeps [HermesUiState.currentRuntimeId], [HermesUiState.homeMessages] and its
     * input while the thread runs in [HermesUiState.thread]; the UI shows the thread instead of the
     * chat, and the orb is not shown at all.
     */
    val threadOpen: Boolean get() = _ui.value.thread != null

    /** Open the thread list of the job with [jobKey] over the chat. */
    fun openJob(jobKey: String, fromDrawer: Boolean = false) {
        if (jobKey.isBlank()) return
        _ui.update {
            it.copy(
                openJob = jobKey,
                drawerOpen = false,
                jobFromDrawer = fromDrawer,
                sessionFromDrawer = false,
            )
        }
    }

    /**
     * Close the job's thread list and go back where it was opened from: the sessions drawer when the
     * job was picked there, the chat otherwise. Unwinding one level per back press is what the user
     * expects — drawer, job, thread — instead of collapsing straight to the conversation.
     */
    fun closeJob() {
        _ui.update {
            if (it.openJob == null) it
            else {
                val back = drawerBackTarget(it.jobFromDrawer)
                it.copy(openJob = null, drawerOpen = back.drawerOpen, jobFromDrawer = false)
            }
        }
    }

    /**
     * Open the sessions drawer. The drawer's visibility lives in [HermesUiState.drawerOpen] so a
     * thread picked in it can put the same drawer back on screen when it closes.
     */
    fun openDrawer() {
        // The drawer is now the visible level; whatever was selected from it is behind this one.
        _ui.update { it.copy(drawerOpen = true, sessionFromDrawer = false) }
    }

    /** Close the sessions drawer and go back to the chat. */
    fun closeDrawer() {
        _ui.update {
            if (!it.drawerOpen && !it.sessionFromDrawer) it
            else it.copy(drawerOpen = false, sessionFromDrawer = false)
        }
    }

    /**
     * Open a job thread over the home conversation.
     *
     * The home session is snapshotted first ([HomeSnapshot]) and never touched afterwards: the
     * thread's transcript is resumed into [HermesUiState.thread], not into the home messages, so
     * [closeThread] can put the conversation back exactly as it was. The snapshot is taken once —
     * a second thread opened from inside a thread keeps the original home state.
     *
     * A home turn still running is stopped first: its deltas would otherwise stream into a frozen
     * snapshot nobody sees, and the server would keep spending tokens on a reply the user cannot
     * read until the thread closes.
     *
     * [from] records where back must land: [ThreadReturn.SHEET] when the thread was picked from a
     * job's own thread list, [ThreadReturn.DRAWER] when it was picked in the sessions drawer, and
     * [ThreadReturn.CHAT] for a notification, a deep link or any other entry point. Every other
     * list is left behind, so its back goes to the chat rather than to a stale list.
     */
    fun openThread(storedId: String, from: ThreadReturn = ThreadReturn.CHAT) {
        val id = storedId.trim()
        if (id.isEmpty()) return
        val state = _ui.value
        if (state.thread?.storedId == id && !state.thread.loading) return
        awaitingAutoListen = false
        autoListenJob?.cancel()
        if (state.running) interrupt()
        stopVoice()
        stopTts()
        // The home queue belongs to the home conversation: it is snapshotted below and set aside,
        // so nothing typed for the thread can be posted into it (and vice versa).
        drainJob?.cancel()
        switchJob?.cancel()
        val generation = ++switchGeneration
        val current = _ui.value
        if (homeSnapshot == null) {
            homeSnapshot = HomeSnapshot(
                runtimeId = current.currentRuntimeId,
                storedId = current.currentStoredId,
                title = current.title,
                model = current.model,
                messages = current.homeMessages,
                input = current.input,
                queued = current.queued,
                // The turn was just interrupted, so the snapshot is a settled conversation.
                running = false,
                historyLoaded = current.homeHistoryLoaded,
                hasMore = current.homeHasMore,
                historyFailed = current.homeHistoryFailed,
            )
        }
        val title = sessionTitle(id)
        AppLog.add("open thread $id ($title)")
        _ui.update {
            val list = listToReturnTo(from, it.openJob, it.drawerOpen)
            it.copy(
                thread = ThreadState(storedId = id, title = title, loading = true),
                threadReturn = from,
                // Only the list the thread was picked from stays behind it; every other entry
                // point returns to the chat, so a list left open earlier must not reappear.
                openJob = list.openJob,
                drawerOpen = list.drawerOpen,
                // A thread always owns the next back press: a plain session's drawer marker belongs
                // to the chat underneath, not to this screen. Keep the job's own drawer marker only
                // when that job list is still the level behind the thread.
                sessionFromDrawer = false,
                jobFromDrawer = list.openJob != null && it.jobFromDrawer,
                // The visible queue is the thread's now; the home queue waits in the snapshot.
                queued = emptyList(),
            )
        }
        threadJob?.cancel()
        threadJob = scope.launch {
            resumeSession(id, generation = generation, intoThread = true)
        }
    }

    /**
     * Close the thread and put the home conversation back, exactly as it was.
     *
     * No round-trip: the snapshot holds the messages, the ids, the title, the draft, the queue and
     * the running flag the home chat had when the thread was opened. The ids are the ones the
     * gateway gave that session, so the next message goes to the same conversation the user left.
     */
    fun closeThread() {
        val snapshot = homeSnapshot
        if (_ui.value.thread == null && snapshot == null) return
        homeSnapshot = null
        threadJob?.cancel()
        // A resume that lands after the close must not paint into the restored home conversation.
        switchGeneration++
        AppLog.add("close thread -> home ${snapshot?.storedId}")
        _ui.update { state ->
            // A thread picked from a job's list reveals that same list again, one picked in the
            // drawer reopens the drawer, and every other entry point (a notification, a deep
            // link) lands on the chat.
            val list = listToReturnTo(state.threadReturn, state.openJob, state.drawerOpen)
            if (snapshot == null) {
                state.copy(
                    thread = null,
                    threadReturn = ThreadReturn.CHAT,
                    openJob = list.openJob,
                    drawerOpen = list.drawerOpen,
                    sessionFromDrawer = false,
                    jobFromDrawer = list.openJob != null && state.jobFromDrawer,
                )
            } else {
                state.copy(
                    thread = null,
                    threadReturn = ThreadReturn.CHAT,
                    openJob = list.openJob,
                    drawerOpen = list.drawerOpen,
                    sessionFromDrawer = false,
                    jobFromDrawer = list.openJob != null && state.jobFromDrawer,
                    currentRuntimeId = snapshot.runtimeId,
                    currentStoredId = snapshot.storedId,
                    title = snapshot.title,
                    model = snapshot.model,
                    homeMessages = snapshot.messages,
                    homeHistoryLoaded = snapshot.historyLoaded,
                    homeHasMore = snapshot.hasMore,
                    homeLoadingOlder = false,
                    homeHistoryFailed = snapshot.historyFailed,
                    input = snapshot.input,
                    queued = snapshot.queued,
                    running = snapshot.running,
                    error = null,
                )
            }
        }
        // A home message queued before the thread was opened may go now: its turn is over.
        drainQueue()
    }

    /**
     * The row title of [storedId] — "Tetris · razvoj" for a job thread, the plain title for a
     * conversation — or an empty string when it is not listed yet. The ⚙ marker and a
     * [hr.sting.hermes.data.JOB_ENGINE_SUFFIX] mark are display machinery, so neither reaches the
     * thread's top bar.
     */
    private fun sessionTitle(storedId: String): String {
        val state = _ui.value
        state.sessions.firstOrNull { it.id == storedId }?.let { return it.displayTitle }
        return state.jobs.asSequence()
            .flatMap { job -> job.threads.asSequence() }
            .firstOrNull { it.id == storedId }
            ?.displayTitle
            .orEmpty()
    }

    /**
     * The runtime id of the conversation on screen.
     *
     * A thread is only ever interrupted in its own session: while one is open the home runtime id is
     * deliberately not a fallback, or stopping a thread would stop the home turn instead.
     */
    private fun visibleRuntimeId(): String? {
        val state = _ui.value
        val thread = state.thread
        return if (thread != null) thread.runtimeId else state.currentRuntimeId
    }

    /**
     * Load a resumed thread into [HermesUiState.thread].
     *
     * Deliberately does not touch the home ids or the stored [hr.sting.hermes.data.SettingsStore]
     * last-session id: the thread is a look over the conversation, not a switch of it, and opening
     * one must not change what the next launch resumes.
     *
     * [hydrating] keeps the thread on its spinner: the resume carried no transcript, so the REST
     * page that follows is what makes the thread ready — marking it loaded here would flash the
     * "no messages yet" line the hydration is there to replace.
     */
    private fun applyThread(result: JsonObject, storedId: String, hydrating: Boolean = false) {
        val runtimeId = result.str("session_id")
        val info = result.obj("info") ?: JsonObject(emptyMap())
        val running = info.bool("running") || result.bool("running")
        val messages = transcriptOf(result)
        _ui.update { state ->
            val thread = state.thread ?: return@update state
            if (thread.storedId != storedId) return@update state
            state.copy(
                thread = thread.copy(
                    storedId = storedId,
                    runtimeId = runtimeId.ifBlank { thread.runtimeId },
                    title = info.str("title").ifBlank { thread.title },
                    messages = mergeHistory(thread.messages, messages),
                    running = running,
                    loading = hydrating && messages.isEmpty(),
                ),
            )
        }
    }

    /** The thread could not be opened: say so on the thread screen, never by emptying the home chat. */
    private fun failThread(message: String) {
        _ui.update { state ->
            val thread = state.thread ?: return@update state
            state.copy(thread = thread.copy(loading = false, running = false), error = message)
        }
    }

    /**
     * The home conversation as it was when a thread was opened — restored verbatim by [closeThread].
     * The queue is part of it because queued text belongs to the conversation it was typed in.
     */
    private data class HomeSnapshot(
        val runtimeId: String?,
        val storedId: String?,
        val title: String,
        val model: String,
        val messages: List<ChatMessage>,
        val input: String,
        val queued: List<QueuedMessage>,
        val running: Boolean,
        /** How much of the home transcript was fetched over REST, and whether more remains. */
        val historyLoaded: Int = 0,
        val hasMore: Boolean = false,
        val historyFailed: Boolean = false,
    )

    // ── Voice ─────────────────────────────────────────────────────────────

    fun setUiMode(mode: String) {
        uiMode = mode
    }

    /** Switch auto/start-stop from the main screen, without opening Settings. */
    fun setMicMode(manual: Boolean) {
        val mode = if (manual) "manual" else "auto"
        if (_ui.value.settings.micMode == mode) return
        val updated = settingsStore.current.copy(micMode = mode)
        settingsStore.save(updated)
        _ui.update { it.copy(settings = updated) }
        AppLog.add("mic mode: $mode")
    }

    /**
     * The voice service exists only while there is something to listen for: the always-on wake word,
     * or a dictation session that is actually running.
     *
     * Starting it with the microphone open is the controller's job (this watcher); the service itself
     * stops once the dictation ends and the wake word is off, so no foreground notification sits
     * there promising to listen when nothing does. Hands-free is a voice-mode flag, not a service
     * keep-alive.
     */
    private fun watchVoiceSessionService() {
        scope.launch {
            _ui.map { it.voiceState }.distinctUntilChanged().collect { state ->
                val dictating = state == "listening" || state == "transcribing"
                if (dictating) {
                    HermesService.start(app)
                } else if (!settingsStore.current.wakeWordEnabled) {
                    HermesService.stop(app)
                }
            }
        }
    }

    fun startVoice() {
        awaitingAutoListen = false
        autoListenJob?.cancel()
        // The voice loop belongs to the home conversation: a job thread is text only, and a reply
        // spoken from behind the thread view would be a reply the orb must never render.
        if (_ui.value.thread != null) {
            _ui.update { it.copy(notice = app.getString(R.string.thread_voice_home_only)) }
            return
        }
        if (_ui.value.running) {
            _ui.update {
                it.copy(notice = app.getString(R.string.hermes_still_answering))
            }
            return
        }
        if (_ui.value.voiceState == "speaking") {
            // Rotation / launch intent: never start the mic over the TTS.
            return
        }
        if (_ui.value.voiceState == "listening") {
            // In start-stop mode the second tap finishes the utterance; in auto
            // mode it discards the capture, as before.
            if (_ui.value.manualCapture) finishVoice() else stopVoice()
            return
        }
        if (_ui.value.voiceState == "transcribing") {
            stopVoice()
            return
        }
        if (rpc?.isReady() != true) {
            _ui.update {
                it.copy(error = app.getString(R.string.not_connected_check_settings))
            }
            return
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _ui.update {
                it.copy(error = app.getString(R.string.allow_mic_in_settings))
            }
            return
        }
        val manual = _ui.value.settings.micMode == "manual"
        val google = _ui.value.settings.sttEngine == "google" && androidStt.isAvailable()
        when {
            manual && google -> startVoiceManualGoogle()
            !manual && google -> startVoiceGoogle()
            else -> startVoiceServer(manual)
        }
    }

    /**
     * Start-stop dictation on top of Google's recognizer: partial text appears while
     * the user speaks; when Google ends a segment on its own the text is kept and the
     * recognizer restarts, so only the user's tap sends the message.
     */
    private fun startVoiceManualGoogle() {
        AppLog.add("stt google manual start")
        manualTranscript.clear()
        manualGoogleActive = true
        manualFinishing = false
        manualRestartDelay = 250L
        _ui.update {
            it.copy(
                voiceState = "listening",
                manualCapture = true,
                partialTranscript = "",
                error = null,
                notice = null,
            )
        }
        scope.launch {
            delay(300)
            if (manualGoogleActive && !manualFinishing && !androidStt.start("hr-HR")) {
                completeManualGoogle(error = app.getString(R.string.google_stt_unavailable))
            }
        }
    }

    private fun manualText(partial: String): String {
        val prefix = manualTranscript.toString()
        return if (prefix.isBlank()) partial else "$prefix $partial"
    }

    private fun scheduleManualRestart() {
        manualRestartJob?.cancel()
        manualRestartJob = scope.launch {
            delay(manualRestartDelay)
            if (manualGoogleActive && !manualFinishing) {
                if (!androidStt.start("hr-HR")) {
                    completeManualGoogle(error = app.getString(R.string.google_stt_unavailable))
                }
            }
        }
    }

    private fun finishManualGoogle() {
        manualFinishing = true
        _ui.update { it.copy(voiceState = "transcribing", manualCapture = false) }
        androidStt.stopListening()
        // Safety net: if the recognizer never reports a final, send what we have.
        scope.launch {
            delay(4_000)
            if (manualGoogleActive && manualFinishing) completeManualGoogle()
        }
    }

    private fun completeManualGoogle(error: String? = null) {
        if (!manualGoogleActive) return
        manualGoogleActive = false
        manualFinishing = false
        manualRestartJob?.cancel()
        androidStt.cancel()
        val text = manualTranscript.toString().trim()
        manualTranscript.clear()
        if (error != null) {
            _ui.update {
                it.copy(voiceState = "idle", manualCapture = false, partialTranscript = "", error = error)
            }
            return
        }
        if (text.isBlank()) {
            _ui.update {
                it.copy(
                    voiceState = "idle",
                    manualCapture = false,
                    partialTranscript = "",
                    notice = app.getString(R.string.did_not_hear),
                )
            }
            return
        }
        AppLog.add("stt google manual: ${text.length} chars")
        _ui.update { it.copy(voiceState = "idle", manualCapture = false, partialTranscript = "") }
        sendMessage(text, fromVoice = true)
    }

    /**
     * Start-stop mode: the local recorder runs without VAD and the second tap
     * ([finishVoice]) ends it. Google's recognizer endpoints on its own schedule
     * and ignores the silence extras, so it cannot hold the mic open.
     */
    fun finishVoice() {
        if (_ui.value.voiceState != "listening" || !_ui.value.manualCapture) return
        AppLog.add("voice: manual stop")
        if (manualGoogleActive) {
            finishManualGoogle()
            return
        }
        _ui.update { it.copy(voiceState = "transcribing", manualCapture = false) }
        recorder.finish()
    }

    private fun startVoiceGoogle() {
        AppLog.add("stt google start")
        _ui.update {
            it.copy(voiceState = "listening", partialTranscript = "", error = null, notice = null)
        }
        scope.launch {
            // Let the wake-word service release the microphone first.
            delay(300)
            if (_ui.value.voiceState != "listening") return@launch
            if (!androidStt.start("hr-HR")) {
                _ui.update {
                    it.copy(notice = app.getString(R.string.google_stt_unavailable))
                }
                startVoiceServer()
            }
        }
    }

    private fun startVoiceServer(manual: Boolean = false) {
        if (voiceJob?.isActive == true) return
        voiceJob = scope.launch {
            _ui.update {
                it.copy(
                    voiceState = "listening",
                    manualCapture = manual,
                    partialTranscript = "",
                    error = null,
                    notice = null,
                )
            }
            try {
                val live = if (manual) rest?.let { LiveStt(it) } else null
                if (live != null) {
                    live.onPartial = { text ->
                        _ui.update { it.copy(partialTranscript = text) }
                    }
                    val connected = runCatching { live.connect() }.getOrDefault(false)
                    AppLog.add(
                        "live stt: " + if (connected) "connected" else "unavailable, batch fallback",
                    )
                    if (connected) liveStt = live else live.cancel()
                }
                val wav = recorder.record(
                    maxDurationMs = if (manual) 60_000 else 30_000,
                    manual = manual,
                    onFrame = { pcm -> liveStt?.push(pcm) },
                )
                if (wav.size <= 44) {
                    liveStt?.cancel()
                    liveStt = null
                    _ui.update { it.copy(voiceState = "idle", manualCapture = false) }
                    return@launch
                }
                _ui.update { it.copy(voiceState = "transcribing", manualCapture = false) }
                val client = rest ?: return@launch
                val liveSession = liveStt
                liveStt = null
                val transcript = (liveSession?.finish() ?: client.transcribe(wav)).trim()
                if (transcript.isBlank()) {
                    _ui.update {
                        it.copy(
                            voiceState = "idle",
                            notice = app.getString(R.string.did_not_hear),
                        )
                    }
                    return@launch
                }
                sendMessage(transcript, fromVoice = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _ui.update { it.copy(voiceState = "idle", manualCapture = false) }
                throw cancelled
            } catch (error: Exception) {
                _ui.update {
                    it.copy(voiceState = "idle", manualCapture = false, error = humanError(error))
                }
            }
        }
    }

    fun stopVoice() {
        manualGoogleActive = false
        manualFinishing = false
        manualRestartJob?.cancel()
        manualTranscript.clear()
        androidStt.cancel()
        liveStt?.cancel()
        liveStt = null
        recorder.cancel()
        voiceJob?.cancel()
        voiceJob = null
        _ui.update { it.copy(voiceState = "idle", manualCapture = false, partialTranscript = "") }
    }

    /** Manual "read this aloud" / TTS test; independent of the current turn. */
    fun speakText(text: String) {
        val client = rest
        val clean = SpeechText.sanitize(text)
        if (clean.isBlank()) return
        if (!_ui.value.settings.ttsEnabled) {
            _ui.update {
                it.copy(notice = app.getString(R.string.voice_replies_disabled))
            }
            return
        }
        AppLog.add("tts manual: ${clean.length} chars")
        stopTts()
        androidTtsFailed = false
        speakThisTurn = true
        ttsStarted = true
        turnReply.clear()
        turnReply.append(clean)
        if (useAndroidTtsForTurn()) {
            usingAndroidTts = true
            startAndroidTts()
            androidTts.feed(clean)
            androidTts.finish()
        } else {
            val online = client ?: return
            tts.start(online, scope)
            tts.feed(clean)
            tts.finish()
        }
        _ui.update { it.copy(voiceState = "speaking") }
    }

    fun testTts() = speakText(app.getString(R.string.tts_test_text))

    /**
     * Android's own engine can start speaking before the first sentence has
     * even finished arriving on the network. Hermes/Gabrijela remains the
     * higher-quality option and the fallback.
     */
    private fun useAndroidTtsForTurn(): Boolean {
        val settings = _ui.value.settings
        if (settings.ttsEngine != "android" || androidTtsFailed) return false
        if (androidTts.isReady && !androidTts.isAvailable) {
            androidTtsFailed = true
            _ui.update {
                it.copy(notice = app.getString(R.string.android_tts_no_croatian))
            }
            return false
        }
        return true
    }

    private fun startAndroidTts() {
        usingAndroidTts = true
        androidTts.start(
            onStart = {
                scope.launch {
                    ttsSpeaking = true
                    _ui.update { it.copy(voiceState = "speaking") }
                }
            },
            onDone = {
                scope.launch {
                    ttsSpeaking = false
                    _ui.update {
                        it.copy(voiceState = if (it.running) "thinking" else "idle")
                    }
                    maybeAutoListen()
                }
            },
            onError = { message ->
                scope.launch { fallbackAndroidTts(message) }
            },
        )
    }

    private fun fallbackAndroidTts(message: String) {
        if (androidTtsFailed || !speakThisTurn) return
        androidTtsFailed = true
        usingAndroidTts = false
        VoiceDiagnostics.update { it.copy(lastTts = "failed: $message") }
        AppLog.add("android tts failed: $message -> Hermes fallback")
        if (message.contains("hrvatski", ignoreCase = true)) {
            _ui.update {
                it.copy(notice = app.getString(R.string.android_tts_no_croatian))
            }
        }
        androidTts.stop()
        val client = rest ?: return
        val text = SpeechText.sanitize(turnReply.toString()).ifBlank {
            SpeechText.sanitize(
                // The orb replays the home conversation; a thread's reply is never spoken.
                _ui.value.homeMessages.lastOrNull {
                    it.role == MessageRole.ASSISTANT && it.text.isNotBlank()
                }?.text.orEmpty(),
            )
        }
        if (text.isBlank()) return
        ttsSpeaking = true
        if (!ttsStarted) ttsStarted = true
        tts.start(client, scope)
        tts.feed(text)
        VoiceDiagnostics.update { it.copy(lastTts = "starting") }
        _ui.update { it.copy(voiceState = "speaking") }
        // If the reply already completed while Android was initializing,
        // finishTts() will not run again for this fallback.
        if (!_ui.value.running) {
            tts.finish()
            ttsStarted = false
        }
    }

    private fun feedTts(delta: String) {
        if (delta.isBlank()) return
        if (!speakThisTurn || !_ui.value.settings.ttsEnabled) return
        speechBuffer.append(delta)
        flushSpeechSentences(flush = false)
    }

    /**
     * Both TTS engines get clean sentences, never raw Markdown deltas. This is
     * also why tokens such as ``**`` and ``[](…)`` cannot leak into the audio.
     */
    private fun flushSpeechSentences(flush: Boolean) {
        if (!speakThisTurn) {
            speechBuffer.clear()
            return
        }
        val sentences = SpeechText.extract(speechBuffer, flush)
        sentences.forEach { emitSpeechSentence(it) }
    }

    private fun emitSpeechSentence(sentence: String) {
        if (sentence.isBlank()) return
        val state = _ui.value
        if (!speakThisTurn || !state.settings.ttsEnabled) return
        val android = useAndroidTtsForTurn()
        val client = rest
        if (!android && client == null) return
        if (!ttsStarted) {
            ttsStarted = true
            VoiceDiagnostics.update { it.copy(lastTts = "starting") }
            if (android) {
                startAndroidTts()
            } else {
                tts.start(client ?: return, scope)
            }
            _ui.update { it.copy(voiceState = "speaking") }
        }
        // Keep the player chosen at the start of this turn; a setting change
        // must not cut the answer in half.
        if (usingAndroidTts) androidTts.feed(sentence) else tts.feed(sentence)
    }

    private fun finishTts() {
        if (!speakThisTurn) {
            speechBuffer.clear()
            ttsStarted = false
            _ui.update {
                it.copy(voiceState = if (it.running) "thinking" else "idle")
            }
            // A voice turn with TTS disabled should still continue listening;
            // a typed turn has awaitingAutoListen=false and stops here.
            maybeAutoListen()
            return
        }
        flushSpeechSentences(flush = true)
        if (ttsStarted) {
            if (usingAndroidTts) androidTts.finish() else tts.finish()
            ttsStarted = false
            // Safety net for a provider that produced no audio: don't wait for
            // onSpeaking(false) forever.
            autoListenJob?.cancel()
            autoListenJob = scope.launch {
                delay(15_000)
                maybeAutoListen()
            }
        } else {
            _ui.update {
                it.copy(voiceState = if (it.running) "thinking" else "idle")
            }
            if (_ui.value.settings.continuousVoice) maybeAutoListen()
        }
    }

    /** After a spoken answer, open the mic again for the next turn. */
    private fun maybeAutoListen() {
        if (!awaitingAutoListen) return
        if (!_ui.value.settings.continuousVoice) return
        // Start-stop means the user decides when the mic closes; never re-open it by itself.
        if (_ui.value.settings.micMode == "manual") return
        if (uiMode != "voice") return
        if (_ui.value.running) return
        if (_ui.value.approval != null || _ui.value.clarify != null) return
        if (ttsSpeaking) return
        if (rpc?.isReady() != true) return
        awaitingAutoListen = false
        autoListenJob?.cancel()
        autoListenJob = scope.launch {
            delay(500)
            if (_ui.value.settings.continuousVoice && uiMode == "voice" &&
                !_ui.value.running && _ui.value.approval == null &&
                _ui.value.clarify == null && rpc?.isReady() == true
            ) {
                AppLog.add("continuous voice: re-listen")
                startVoice()
            }
        }
    }

    private fun stopTts() {
        ttsStarted = false
        speakThisTurn = false
        usingAndroidTts = false
        ttsSpeaking = false
        speechBuffer.clear()
        tts.stop()
        androidTts.stop()
    }

    // ── Turns ─────────────────────────────────────────────────────────────

    fun updateInput(value: String) {
        _ui.update { state ->
            // A thread keeps its own draft: typing in it never touches the home chat's input.
            val thread = state.thread
            if (thread != null) {
                state.copy(thread = thread.copy(draft = value))
            } else {
                state.copy(input = value)
            }
        }
    }

    fun addAttachment(attachment: PendingAttachment) {
        if (attachment.bytes.isEmpty()) {
            _ui.update { it.copy(error = app.getString(R.string.attachment_empty_error)) }
            return
        }
        if (attachment.bytes.size > MAX_ATTACHMENT_BYTES) {
            _ui.update {
                it.copy(
                    error = app.getString(
                        R.string.attachment_too_large_error,
                        MAX_ATTACHMENT_BYTES / (1024 * 1024),
                    ),
                )
            }
            return
        }
        _ui.update {
            it.copy(
                pendingAttachments = (it.pendingAttachments + attachment).take(6),
                error = null,
            )
        }
        AppLog.add("attachment added: ${attachment.kind} ${attachment.name} ${attachment.bytes.size}B")
    }

    fun removeAttachment(id: String) {
        _ui.update { it.copy(pendingAttachments = it.pendingAttachments.filterNot { a -> a.id == id }) }
    }

    fun clearAttachments() {
        _ui.update { it.copy(pendingAttachments = emptyList()) }
    }

    private suspend fun uploadAttachments(sid: String, attachments: List<PendingAttachment>): List<String> {
        val client = rpc
            ?: throw RpcError(0, app.getString(R.string.server_connection_not_open))
        val fileRefs = mutableListOf<String>()
        for (attachment in attachments) {
            if (attachment.bytes.size > MAX_ATTACHMENT_BYTES) {
                throw RpcError(
                    0,
                    app.getString(R.string.attachment_named_too_large, attachment.name),
                )
            }
            val encoded = Base64.encodeToString(attachment.bytes, Base64.NO_WRAP)
            when (attachment.kind) {
                AttachmentKind.IMAGE -> {
                    client.call(
                        "image.attach_bytes",
                        jsonObject(
                            "session_id" to sid,
                            "content_base64" to encoded,
                            "filename" to attachment.name,
                            "ext" to attachment.name.substringAfterLast('.', "jpg"),
                        ),
                    )
                }
                AttachmentKind.PDF -> {
                    client.call(
                        "pdf.attach",
                        jsonObject(
                            "session_id" to sid,
                            "content_base64" to encoded,
                            "filename" to attachment.name,
                            "first_page" to 1,
                            "last_page" to 5,
                        ),
                    )
                }
                AttachmentKind.FILE -> {
                    val result = client.call(
                        "file.attach",
                        jsonObject(
                            "session_id" to sid,
                            "data_url" to "data:${attachment.mimeType};base64,$encoded",
                            "name" to attachment.name,
                        ),
                    )
                    val path = result.strOrNull("path")
                    val ref = result.strOrNull("ref_text")
                    if (!path.isNullOrBlank()) {
                        fileRefs += buildString {
                            append(app.getString(R.string.attached_file_prefix)).append(path)
                            if (!ref.isNullOrBlank()) append(" (").append(ref).append(")")
                        }
                    }
                }
            }
            AppLog.add("attached ${attachment.kind} ${attachment.name} (${attachment.bytes.size}B)")
        }
        return fileRefs
    }

    /**
     * Send the composer text of the conversation on screen.
     *
     * The default argument is empty on purpose: the draft is resolved here ([HermesUiState.visibleDraft]),
     * so a message typed in a job thread goes out of the thread's draft and the home chat's input is
     * left exactly as it was.
     */
    fun sendMessage(text: String = "", fromVoice: Boolean = false) {
        val state = _ui.value
        val thread = state.thread
        val trimmed = text.trim().ifBlank { state.visibleDraft.trim() }
        // Attachments are the home composer's: a thread sends text (jobs take their own files).
        val attachments = if (thread == null) state.pendingAttachments else emptyList()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        awaitingAutoListen = fromVoice && thread == null
        // A turn is running: the message waits instead of being thrown away, and the
        // composer is free for the next one.
        if (state.visibleRunning) {
            _ui.update { current ->
                val open = current.thread
                val queued = current.queued + QueuedMessage(text = trimmed, attachments = attachments)
                if (open != null) {
                    current.copy(
                        queued = queued,
                        thread = open.copy(draft = ""),
                        notice = app.getString(R.string.message_queued),
                    )
                } else {
                    current.copy(
                        queued = queued,
                        input = "",
                        pendingAttachments = emptyList(),
                        notice = app.getString(R.string.message_queued),
                    )
                }
            }
            AppLog.add("message queued (${trimmed.length} chars, ${attachments.size} files)")
            return
        }
        if (!submitTurn(trimmed, attachments, fromVoice && thread == null, originOf(thread, fromVoice))) return
        // The text and the attachments belong to the turn now; whatever is typed next is a
        // new message (it may be typed while this turn runs).
        _ui.update { current ->
            val open = current.thread
            if (open != null) {
                current.copy(thread = open.copy(draft = ""))
            } else {
                current.copy(input = "", pendingAttachments = emptyList())
            }
        }
    }

    /**
     * Hand the app's own job machinery to the connected Hermes as one normal user message.
     *
     * The bundle is packed from the APK's assets ([BootstrapBundle]) and travels through the same
     * [sendMessage] path as typed text: no upload, no second connection. Settings closes first and
     * the chat is requested so the user can watch the agent unpack and install it. A bundle over
     * [BootstrapBundle.MAX_MESSAGE_BYTES] is refused here, before anything is sent.
     */
    fun installJobBundle(serverUrl: String) {
        if (serverUrl.isBlank()) {
            _ui.update { it.copy(notice = app.getString(R.string.install_bundle_no_server)) }
            return
        }
        when (val plan = BootstrapBundle.plan(app)) {
            is BootstrapPlan.Ready -> {
                AppLog.add(
                    "bootstrap bundle: ${plan.version}, ${plan.files.size} files, " +
                        "${plan.body.byteSize} bytes",
                )
                _ui.update {
                    it.copy(
                        showSettings = false,
                        chatRequestVersion = it.chatRequestVersion + 1,
                        notice = app.getString(R.string.install_bundle_sent, plan.body.byteSize),
                    )
                }
                sendMessage(plan.body.text)
            }

            is BootstrapPlan.TooLarge -> _ui.update {
                it.copy(
                    error = app.getString(
                        R.string.install_bundle_too_large,
                        plan.bodyBytes / 1024,
                        plan.bodyBytes,
                        plan.limitBytes / 1024,
                    ),
                )
            }

            is BootstrapPlan.Failed -> _ui.update {
                it.copy(error = app.getString(R.string.install_bundle_failed, plan.reason))
            }
        }
    }

    /**
     * Where a message written in the composer on screen came from. A job thread wins over voice:
     * the thread composer is text-only, and a thread send belongs to the job, not to the home
     * conversation — the two facts a label has to keep apart.
     */    private fun originOf(thread: ThreadState?, fromVoice: Boolean): MessageOrigin = when {
        thread != null -> MessageOrigin.THREAD
        fromVoice -> MessageOrigin.VOICE
        else -> MessageOrigin.TYPED
    }

    /**
     * Send one message. The direct path from [sendMessage] and the only path a queued
     * message takes ([drainQueue]). Returns false when the message could not be taken
     * because the link is down.
     *
     * The message goes to the conversation on screen: the open job thread when there is one,
     * the home session otherwise. [threadId] is read once and every update is matched against it,
     * so a thread closed while the send is in flight is not painted into the home chat.
     *
     * [origin] travels with the message so its bubble can say how it was made. A message that
     * waited in the queue is [MessageOrigin.QUEUED] whichever composer typed it: the queue is the
     * path that explains why it appeared late.
     */
    private fun submitTurn(
        trimmed: String,
        attachments: List<PendingAttachment>,
        fromVoice: Boolean,
        origin: MessageOrigin,
    ): Boolean {
        val client = rpc
        if (client == null || !client.isReady()) {
            _ui.update {
                it.copy(
                    error = app.getString(R.string.not_connected_check_settings),
                )
            }
            return false
        }
        val thread = _ui.value.thread
        // A thread that has not finished its lazy resume has no runtime id yet: sending now would
        // either fail or land in the home session.
        if (thread != null && thread.runtimeId.isNullOrBlank()) {
            _ui.update { it.copy(error = app.getString(R.string.thread_not_loaded)) }
            return false
        }
        // The conversation this turn belongs to: null is the home chat.
        val threadId = thread?.storedId
        val threadSid = thread?.runtimeId
        stopTts()
        turnReply.clear()
        speechBuffer.clear()
        androidTtsFailed = false
        speakThisTurn = thread == null && fromVoice && _ui.value.settings.ttsEnabled
        AppLog.add(
            "send message (${trimmed.length} chars, ${attachments.size} files, voice=$fromVoice, " +
                "tts=$speakThisTurn, thread=$threadId)",
        )
        if (fromVoice && !_ui.value.settings.ttsEnabled && thread == null) {
            _ui.update {
                it.copy(notice = app.getString(R.string.voice_replies_disabled_text_only))
            }
        }
        scope.launch {
            try {
                val sid = threadSid ?: run {
                    if (_ui.value.currentRuntimeId == null) createSession()
                    _ui.value.currentRuntimeId
                } ?: return@launch
                val fileRefs = if (attachments.isNotEmpty()) {
                    _ui.update { it.copy(notice = app.getString(R.string.sending_attachments)) }
                    val refs = uploadAttachments(sid, attachments)
                    _ui.update { it.copy(notice = null) }
                    refs
                } else {
                    emptyList()
                }
                val displayText = buildString {
                    attachments.forEach { append("📎 ${it.name}\n") }
                    append(trimmed.ifBlank { app.getString(R.string.attachment_prompt) })
                }
                val promptText = buildString {
                    if (trimmed.isNotBlank()) append(trimmed)
                    fileRefs.forEach { ref ->
                        if (isNotEmpty()) append("\n\n")
                        append(ref)
                    }
                    if (isEmpty()) append(app.getString(R.string.attachment_prompt))
                }
                val userMessage = ChatMessage(role = MessageRole.USER, text = displayText, origin = origin)
                _ui.update { state ->
                    val open = state.thread
                    if (threadId == null) {
                        state.copy(
                            running = true,
                            error = null,
                            lastTurnFromVoice = fromVoice,
                            voiceState = if (fromVoice) "thinking" else "idle",
                            homeMessages = state.homeMessages + userMessage,
                        )
                    } else if (open != null && open.storedId == threadId) {
                        state.copy(
                            thread = open.copy(messages = open.messages + userMessage, running = true),
                            error = null,
                        )
                    } else {
                        state
                    }
                }
                startTurnWatchdog()
                AppLog.add("prompt.submit sid=$sid")
                val submitted = try {
                    client.call(
                        "prompt.submit",
                        jsonObject(
                            "session_id" to sid,
                            "text" to promptText,
                            "surface" to "mobile",
                            "voice" to speakThisTurn,
                        ),
                    )
                } catch (error: Exception) {
                    if (isUnknownVoiceParam(error)) {
                        // Keep working after a Hermes update that restores the
                        // old strict prompt.submit contract. The client-side
                        // SpeechText cleaner still keeps the audio readable.
                        AppLog.add("server rejects voice flag; retrying without it")
                        client.call(
                            "prompt.submit",
                            jsonObject(
                                "session_id" to sid,
                                "text" to promptText,
                                "surface" to "mobile",
                            ),
                        )
                    } else {
                        // Recovering rebuilds the HOME session; a thread send must not do that.
                        if (!isSessionNotFound(error) || threadId != null) throw error
                        AppLog.add("prompt hit stale session, recovering once")
                        recoverSession()
                        val fresh = _ui.value.currentRuntimeId
                            ?: throw RpcError(
                                0,
                                app.getString(R.string.session_could_not_recover),
                            )
                        client.call(
                            "prompt.submit",
                            jsonObject(
                                "session_id" to fresh,
                                "text" to trimmed,
                                "surface" to "mobile",
                            ),
                        )
                    }
                }
                AppLog.add("prompt.submit -> ${submitted.str("status")}")
                PromptLog.record(origin, displayText)
            } catch (error: Exception) {
                AppLog.add("send failed: ${humanError(error)}")
                _ui.update { state ->
                    val open = state.thread
                    if (threadId != null) {
                        // Nothing was posted: the text goes back into the thread's composer.
                        if (open != null && open.storedId == threadId) {
                            state.copy(
                                thread = open.copy(
                                    running = false,
                                    draft = if (open.draft.isBlank()) trimmed else open.draft,
                                ),
                                error = humanError(error),
                            )
                        } else {
                            state.copy(error = humanError(error))
                        }
                    } else {
                        // A failed send must not cost what the user typed: if the composer is
                        // still untouched, the message goes back into it.
                        val restore = state.input.isBlank() && state.pendingAttachments.isEmpty()
                        state.copy(
                            running = false,
                            voiceState = "idle",
                            error = humanError(error),
                            input = if (restore) trimmed else state.input,
                            pendingAttachments = if (restore) attachments else state.pendingAttachments,
                        )
                    }
                }
                drainQueue()
            }
        }
        return true
    }

    /**
     * The turn just ended: send the next queued message, at most one per turn. Never
     * sends while the turn is still running and never while the link is down — a queued
     * message outlives a reconnect.
     */
    private fun drainQueue() {
        // A message.complete can be an interim one: the same turn continues with a tool and
        // re-arms [HermesUiState.running]. Draining a moment later lets that happen first,
        // so the queue never races the server into an "active turn lease" rejection.
        drainJob?.cancel()
        drainJob = scope.launch {
            delay(QUEUE_DRAIN_DELAY_MS)
            sendNextQueued()
        }
    }

    private fun sendNextQueued() {
        val state = _ui.value
        if (state.visibleRunning || state.queued.isEmpty()) return
        if (state.link !is LinkState.Ready || rpc?.isReady() != true) return
        val next = state.queued.first()
        _ui.update { it.copy(queued = it.queued.drop(1)) }
        AppLog.add("queue: sending next (${next.text.length} chars, ${next.attachments.size} files)")
        if (!submitTurn(next.text, next.attachments, fromVoice = false, origin = MessageOrigin.QUEUED)) {
            // A link that dropped between the check and the send must not cost a message.
            _ui.update { it.copy(queued = listOf(next) + it.queued) }
        }
    }

    /** Drop one waiting message (the X on the queue row). */
    fun removeQueued(index: Int) {
        _ui.update { state ->
            if (index !in state.queued.indices) {
                state
            } else {
                state.copy(queued = state.queued.filterIndexed { i, _ -> i != index })
            }
        }
    }

    fun interrupt() {
        awaitingAutoListen = false
        autoListenJob?.cancel()
        turnWatchdogJob?.cancel()
        stopVoice()
        stopTts()
        // Stop has to be visible at once: the RPC below can wait up to 35 s for Ready, and the
        // old order left the app "still answering" (with a spinning placeholder) the whole time.
        // The turn being stopped is the one on screen: an open thread's, or the home chat's.
        _ui.update { state ->
            val thread = state.thread
            val settled = { messages: List<ChatMessage> ->
                messages.map { message ->
                    if (message.role == MessageRole.ASSISTANT && message.streaming) {
                        message.copy(streaming = false)
                    } else {
                        message
                    }
                }
            }
            if (thread != null) {
                state.copy(
                    thread = thread.copy(running = false, messages = settled(thread.messages)),
                )
            } else {
                state.copy(
                    running = false,
                    voiceState = "idle",
                    homeMessages = settled(state.homeMessages),
                )
            }
        }
        val client = rpc
        val sid = visibleRuntimeId()
        if (client == null || sid == null) {
            drainQueue()
            return
        }
        scope.launch {
            runCatching {
                client.call("session.interrupt", jsonObject("session_id" to sid), timeoutMs = 10_000)
            }
            // The server turn is gone only once the interrupt landed; the next queued message
            // waits for that instead of racing into an "active turn lease" rejection.
            drainQueue()
        }
    }

    // ── Server events ─────────────────────────────────────────────────────

    private fun handleEvent(event: GatewayEvent) {
        val state = _ui.value
        val thread = state.thread
        // While a switch is in flight the visible session is unknown (selectSession clears the
        // runtime id first). Events then belong to the session being left — or to the target,
        // whose state the resume replays — so they must not be painted into the cleared view.
        // A thread still loading is the same case: nothing of it is on screen yet.
        val switching = switchJob?.isActive == true || (thread != null && thread.loading)
        // While a thread is open only its session may be painted: the home conversation is a
        // frozen snapshot and must not move underneath the thread view.
        val active = if (thread != null) thread.runtimeId else state.currentRuntimeId
        if (event.sessionId != null && (switching || active != null) &&
            event.sessionId != active
        ) {
            if (event.type == "sessions.changed") scheduleSessionsRefresh()
            return
        }
        // Every event of the visible session is proof the turn is still alive: deltas,
        // thinking, tool chatter and plain status events all push the silence deadline out.
        lastEventAt = SystemClock.elapsedRealtime()
        when (event.type) {
            "message.start" -> addAssistantPlaceholder()
            "message.delta" -> {
                val delta = event.payload.str("text")
                appendDelta(delta)
                turnReply.append(delta)
                feedTts(delta)
            }
            "message.complete" -> {
                val fullText = event.payload.str("text")
                if (fullText.isNotBlank()) {
                    turnReply.clear()
                    turnReply.append(fullText)
                }
                completeAssistant(fullText)
                // Fallback: some replies arrive only as message.complete (no deltas).
                // A voice turn must still be spoken, so start TTS from the final text.
                val ttsFailed = VoiceDiagnostics.state.value.lastTts?.startsWith("failed") == true
                if (speakThisTurn && _ui.value.settings.ttsEnabled && (!ttsStarted || ttsFailed)) {
                    val reply = _ui.value.visibleMessages.lastOrNull {
                        it.role == MessageRole.ASSISTANT && it.text.isNotBlank()
                    }?.text ?: fullText
                    if (reply.isNotBlank()) {
                        if (ttsFailed) {
                            tts.stop()
                            ttsStarted = false
                        }
                        feedTts(reply)
                    }
                }
                finishTts()
            }
            "tool.start" -> addToolStart(event.payload)
            "tool.complete" -> addToolComplete(event.payload)
            "thinking.delta" -> appendThinking(event.payload.str("text"))
            "reasoning.available" -> {
                val text = event.payload.str("text")
                if (text.isNotBlank()) {
                    _ui.update { current ->
                        val messages = current.visibleMessages
                        val last = messages.lastOrNull { it.role == MessageRole.ASSISTANT }
                        if (last != null && last.reasoning.isBlank()) {
                            current.withVisibleMessages(messages.replace(last.id) { it.copy(reasoning = text) })
                        } else {
                            current
                        }
                    }
                }
            }
            "session.title" -> {
                val title = event.payload.str("title")
                if (title.isNotBlank()) {
                    _ui.update { current ->
                        val thread = current.thread
                        if (thread != null) {
                            current.copy(thread = thread.copy(title = title))
                        } else {
                            current.copy(title = title)
                        }
                    }
                }
            }
            "session.info" -> {
                val info = event.payload
                val title = info.str("title")
                // `session.info` is broadcast for every live session, so a rename typed in the
                // sheet for one conversation arrives while another may be on screen. Only the
                // session the event names may write its title into the header; a title that names
                // someone else just refreshes that row in the list.
                val from = event.sessionId
                _ui.update { current ->
                    val thread = current.thread
                    val onScreen = from == null ||
                        from == (thread?.storedId ?: current.currentStoredId) ||
                        from == (thread?.runtimeId ?: current.currentRuntimeId)
                    val shownTitle = if (onScreen) title else ""
                    val sessions = if (!onScreen && title.isNotBlank()) {
                        current.sessions.map { row ->
                            if (row.id == from) row.withTitle(title) else row
                        }
                    } else {
                        current.sessions
                    }
                    if (thread != null) {
                        current.copy(
                            sessions = sessions,
                            thread = thread.copy(
                                title = shownTitle.ifBlank { thread.title },
                                running = info.bool("running") || thread.running,
                            ),
                        )
                    } else {
                        current.copy(
                            sessions = sessions,
                            model = info.str("model").ifBlank { current.model },
                            title = shownTitle.ifBlank { current.title },
                            running = info.bool("running") || current.running,
                        )
                    }
                }
            }
            "error" -> {
                val message = event.payload.strOrNull("message")
                    ?: event.payload.strOrNull("error")
                    ?: app.getString(R.string.hermes_reported_error)
                awaitingAutoListen = false
                autoListenJob?.cancel()
                speakThisTurn = false
                stopTts()
                _ui.update { current ->
                    val thread = current.thread
                    if (thread != null) {
                        current.copy(error = message, thread = thread.copy(running = false))
                    } else {
                        current.copy(error = message, running = false, voiceState = "idle")
                    }
                }
                drainQueue()
            }
            "approval.cancelled" -> _ui.update { it.copy(approval = null) }
            "request.cancel" -> {
                val id = event.payload.strOrNull("id")
                _ui.update {
                    it.copy(
                        approval = if (it.approval?.frameId == id) null else it.approval,
                        clarify = if (it.clarify?.frameId == id) null else it.clarify,
                    )
                }
            }
            "sessions.changed" -> scheduleSessionsRefresh()
            "status.update" -> {
                val running = event.payload["running"]?.toString()?.toBooleanStrictOrNull()
                if (running != null) {
                    _ui.update { current ->
                        val thread = current.thread
                        if (thread != null) {
                            current.copy(thread = thread.copy(running = running))
                        } else {
                            current.copy(running = running)
                        }
                    }
                    // The server says the turn is over; a queue left over from a missing
                    // message.complete must not stall here.
                    if (!running) drainQueue()
                }
            }
        }
    }

    private fun addAssistantPlaceholder() {
        startTurnWatchdog()
        _ui.update { state ->
            val last = state.visibleMessages.lastOrNull()
            if (last?.role == MessageRole.ASSISTANT && last.streaming) return@update state
            state.withVisibleMessages(
                state.visibleMessages + ChatMessage(
                    role = MessageRole.ASSISTANT,
                    streaming = true,
                ),
                runningNow = true,
            )
        }
    }

    private fun appendDelta(delta: String) {
        if (delta.isEmpty()) return
        _ui.update { state ->
            val last = state.visibleMessages.lastOrNull()
            val messages = if (last?.role == MessageRole.ASSISTANT && last.streaming) {
                state.visibleMessages.replace(last.id) { it.copy(text = it.text + delta) }
            } else {
                state.visibleMessages + ChatMessage(
                    role = MessageRole.ASSISTANT,
                    text = delta,
                    streaming = true,
                )
            }
            state.withVisibleMessages(messages, runningNow = true)
        }
    }

    private fun completeAssistant(fullText: String) {
        turnWatchdogJob?.cancel()
        AppLog.add("message.complete (${fullText.length} chars)")
        _ui.update { state ->
            val index = state.visibleMessages.indexOfLast { it.role == MessageRole.ASSISTANT }
            val messages = if (index >= 0) {
                val existing = state.visibleMessages[index]
                state.visibleMessages.replace(existing.id) {
                    it.copy(
                        text = fullText.ifBlank { it.text },
                        streaming = false,
                    )
                }
            } else {
                state.visibleMessages + ChatMessage(
                    role = MessageRole.ASSISTANT,
                    text = fullText,
                    streaming = false,
                )
            }
            state.withVisibleMessages(messages, runningNow = false)
        }
        scheduleSessionsRefresh()
        // The turn is over: the next message typed while it ran may go now.
        drainQueue()
    }

    private fun appendThinking(delta: String) {
        if (delta.isBlank()) return
        _ui.update { state ->
            val index = state.visibleMessages.indexOfLast { it.role == MessageRole.ASSISTANT }
            if (index < 0) return@update state
            val message = state.visibleMessages[index]
            state.withVisibleMessages(
                state.visibleMessages.replace(message.id) { it.copy(reasoning = it.reasoning + delta) },
            )
        }
    }

    private fun addToolStart(payload: JsonObject) {
        // A tool call is part of the same turn even when it arrives after an
        // interim message.complete; re-arm the running state so the orb keeps
        // breathing while the script runs.
        turnWatchdogJob?.cancel()
        startTurnWatchdog()
        val toolId = payload.str("tool_id").ifBlank { UUID.randomUUID().toString() }
        val tool = ChatMessage(
            id = toolId,
            role = MessageRole.TOOL,
            toolName = payload.str("name").ifBlank { "alat" },
            toolContext = payload.strOrNull("context"),
            toolDone = false,
        )
        _ui.update { state ->
            val messages = state.visibleMessages + tool
            if (state.thread != null) {
                // The orb belongs to the home conversation: a thread's tool chatter must not
                // move its voice state.
                state.withVisibleMessages(messages, runningNow = true)
            } else {
                state.copy(
                    running = true,
                    voiceState = if (state.voiceState == "idle") "thinking" else state.voiceState,
                    homeMessages = messages,
                )
            }
        }
    }

    private fun addToolComplete(payload: JsonObject) {
        startTurnWatchdog()
        val toolId = payload.str("tool_id")
        val result = payload.obj("result")
        val output = result?.strOrNull("output")
            ?: result?.strOrNull("error")
            ?: payload["result"]?.toString()
        _ui.update { state ->
            val index = state.visibleMessages.indexOfFirst { it.id == toolId }
            if (index < 0) {
                state.withVisibleMessages(
                    state.visibleMessages + ChatMessage(
                        role = MessageRole.TOOL,
                        toolName = payload.str("name").ifBlank {
                            app.getString(R.string.tool_default)
                        },
                        toolResult = output,
                        toolDone = true,
                    ),
                )
            } else {
                val message = state.visibleMessages[index]
                state.withVisibleMessages(
                    state.visibleMessages.replace(message.id) {
                        it.copy(toolResult = output, toolDone = true)
                    },
                )
            }
        }
    }

    /**
     * The state with the transcript of the conversation on screen — the open job thread, or the
     * home chat — replaced by [messages] and, when given, its running flag.
     *
     * Every streaming update goes through here, so a thread's turn can never paint into the home
     * conversation and the home chat keeps behaving exactly as before when no thread is open.
     */
    private fun HermesUiState.withVisibleMessages(
        messages: List<ChatMessage>,
        runningNow: Boolean? = null,
    ): HermesUiState {
        val open = thread
        return if (open != null) {
            copy(thread = open.copy(messages = messages, running = runningNow ?: open.running))
        } else {
            copy(homeMessages = messages, running = runningNow ?: this.running)
        }
    }

    private fun startTurnWatchdog() {
        turnWatchdogJob?.cancel()
        lastEventAt = SystemClock.elapsedRealtime()
        turnWatchdogJob = scope.launch {
            // A tool can run for minutes without another event; only a long total
            // silence means the turn is really gone. Poll the timestamp instead of
            // sleeping once: a turn that streams for ten minutes, or that waits on an
            // unanswered approval, keeps re-arming itself and must not be killed.
            while (true) {
                val idleMs = SystemClock.elapsedRealtime() - lastEventAt
                if (idleMs < TURN_SILENCE_TIMEOUT_MS) {
                    delay(TURN_SILENCE_TIMEOUT_MS - idleMs)
                    continue
                }
                // The turn on screen: an open thread's, or the home chat's.
                if (!_ui.value.visibleRunning) return@launch
                AppLog.add("turn watchdog: no events for ${TURN_SILENCE_TIMEOUT_MS / 1000}s")
                _ui.update { state ->
                    val thread = state.thread
                    if (thread != null) {
                        state.copy(
                            thread = thread.copy(running = false),
                            error = app.getString(R.string.turn_timeout),
                        )
                    } else {
                        state.copy(
                            running = false,
                            voiceState = "idle",
                            error = app.getString(R.string.turn_timeout),
                        )
                    }
                }
                // The server turn keeps running on its own; leaving it behind makes the
                // next prompt.submit fail with "active turn lease".
                val client = rpc
                val sid = visibleRuntimeId()
                if (client != null && sid != null) {
                    runCatching {
                        client.call(
                            "session.interrupt",
                            jsonObject("session_id" to sid),
                            timeoutMs = 10_000,
                        )
                    }
                }
                drainQueue()
                return@launch
            }
        }
    }

    private fun scheduleSessionsRefresh() {
        sessionsRefreshJob?.cancel()
        sessionsRefreshJob = scope.launch {
            delay(700)
            loadSessions()
        }
    }

    // ── Server -> client requests ─────────────────────────────────────────

    private fun handleRequest(request: GatewayRequest) {
        AppLog.add("server request: ${request.method}")
        if (request.method == "approval" ||
            request.method == "clarify" ||
            request.method == "device.action"
        ) {
            // The turn is parked waiting for the user (approval can stay open for minutes);
            // that is activity, not silence, so the watchdog must not kill it.
            lastEventAt = SystemClock.elapsedRealtime()
            awaitingAutoListen = false
            autoListenJob?.cancel()
        }
        when (request.method) {
            "approval" -> {
                val params = request.params
                val choices = params.arr("choices").mapNotNull {
                    runCatching { it.toString().trim('"') }.getOrNull()
                }.ifEmpty { listOf("once", "deny") }
                _ui.update {
                    it.copy(
                        approval = ApprovalPrompt(
                            frameId = request.id,
                            requestId = params.str("request_id"),
                            command = params.str("command"),
                            description = params.str("description"),
                            choices = choices,
                            allowSession = params.bool("allow_session"),
                            allowPermanent = params.bool("allow_permanent"),
                        ),
                    )
                }
            }
            "device.action" -> handleDeviceAction(request)
            "file.send" -> receiveFile(request)
            "clarify" -> {
                val questions = request.params.objects("questions").map { it.toClarifyQuestion() }
                if (questions.isNotEmpty()) {
                    _ui.update { it.copy(clarify = ClarifyPrompt(request.id, questions)) }
                } else {
                    rpc?.respond(request.id, jsonObject())
                }
            }
            else -> {
                // Desktop-only bridges and secret/sudo prompts cannot be rendered
                // here yet. Decline explicitly so the agent does not wait for a
                // reply that will never come.
                rpc?.respondError(
                    request.id,
                    4404,
                    app.getString(R.string.mobile_unsupported),
                )
                _ui.update {
                    it.copy(
                        notice = app.getString(R.string.desktop_only_action, request.method),
                    )
                }
            }
        }
    }

    /**
     * `device.action` can dial, text, set alarms, launch apps or open URLs.
     * When confirmations are on (the default), the user must approve it in the
     * app first; otherwise a prompt-injected agent could act silently. The
     * request is denied after 90 s so the server never waits forever.
     */
    private fun handleDeviceAction(request: GatewayRequest) {
        val action = DeviceActionCatalog.canonical(request.params.str("action"))
        when (DeviceActionCatalog.policy(settingsStore.current, action)) {
            ActionPolicy.DENY -> {
                rpc?.respond(
                    request.id,
                    jsonObject(
                        "ok" to false,
                        "error" to app.getString(R.string.action_denied_by_policy),
                        "hint" to app.getString(R.string.action_denied_by_policy_hint),
                    ),
                )
                return
            }

            ActionPolicy.ALLOW -> {
                executeDeviceAction(request.id, request.params)
                return
            }

            ActionPolicy.CONFIRM -> Unit
        }
        _ui.value.deviceConfirm?.let { pending ->
                deviceConfirmJob?.cancel()
                rpc?.respond(
                    pending.frameId,
                    jsonObject(
                        "ok" to false,
                        "error" to app.getString(R.string.replaced_by_new_action),
                    ),
                )
            }
            _ui.update {
                it.copy(
                    deviceConfirm = DeviceActionPrompt(
                        frameId = request.id,
                        action = action,
                        description = describeDeviceAction(request.params),
                        params = request.params,
                    ),
                )
            }
            deviceConfirmJob?.cancel()
            deviceConfirmJob = scope.launch {
                delay(90_000)
                _ui.update { state ->
                    if (state.deviceConfirm?.frameId != request.id) return@update state
                    rpc?.respond(
                        request.id,
                        jsonObject(
                            "ok" to false,
                            "error" to app.getString(R.string.user_did_not_confirm),
                        ),
                    )
                    state.copy(
                        deviceConfirm = null,
                        notice = app.getString(R.string.action_timed_out),
                    )
                }
            }
        return
    }

    /**
     * Runs the action and turns Android's "this needs a permission" answer into a card
     * instead of a dead text hint. The frame stays open while the user answers, so a
     * grant re-runs the action once and the agent gets the real result.
     *
     * [retry] is true for that single re-run: a second permission failure is reported,
     * never turned into another card.
     */
    private fun executeDeviceAction(frameId: String, params: JsonObject, retry: Boolean = false) {
        scope.launch {
            val result = DeviceActions.execute(app, params)
            AppLog.add("device.action -> ${result.str("ok")}")
            val needed = result.str("need_permission").trim()
            val askable = !retry &&
                parkedAction == null &&
                !result.bool("ok") &&
                needed.isNotBlank() &&
                SystemPermissions.isRuntime(needed) &&
                !SystemPermissions.isGranted(app, needed)
            if (askable) {
                parkForPermission(frameId, params, result, needed)
                return@launch
            }
            rpc?.respond(frameId, result)
        }
    }

    fun confirmDeviceAction(allow: Boolean) {
        val prompt = _ui.value.deviceConfirm ?: return
        deviceConfirmJob?.cancel()
        deviceConfirmJob = null
        _ui.update { it.copy(deviceConfirm = null) }
        if (!allow) {
            rpc?.respond(
                prompt.frameId,
                jsonObject("ok" to false, "error" to app.getString(R.string.user_denied_action)),
            )
            return
        }
        executeDeviceAction(prompt.frameId, prompt.params)
    }

    // ── Android permissions ───────────────────────────────────────────────

    /**
     * Asks MainActivity to run the system prompt for [permissions]. Several permissions
     * are asked one after another; the answer comes back through [onPermissionsResult].
     * The Settings screen uses this too, so a grant never needs a trip to Android Settings.
     */
    fun requestPermissions(permissions: List<String>) {
        val missing = permissions
            .filter { SystemPermissions.isRuntime(it) && !SystemPermissions.isGranted(app, it) }
            .distinct()
        if (missing.isEmpty()) return
        permissionRequestSeq += 1
        val id = permissionRequestSeq
        _ui.update { it.copy(permissionRequest = PermissionRequestEvent(id, missing)) }
    }

    /** The launcher is done (or the activity came back); apply what the user answered. */
    fun onPermissionsResult(requestId: Long, results: Map<String, Boolean>) {
        val request = _ui.value.permissionRequest
        if (request == null || request.id != requestId) return
        _ui.update { it.copy(permissionRequest = null) }
        SystemPermissions.rememberAsked(app, results.keys)

        val parked = parkedAction
        if (parked == null) {
            updatePromptBlocked()
            return
        }
        if (SystemPermissions.anyGranted(app, parked.gate)) {
            parkedAction = null
            permissionTimeoutJob?.cancel()
            permissionTimeoutJob = null
            _ui.update { it.copy(permissionPrompt = null) }
            // One retry only, and it reports its own result either way.
            executeDeviceAction(parked.frameId, parked.params, retry = true)
            return
        }
        updatePromptBlocked()
    }

    /**
     * Called from `onResume`: the user may have granted the permission on a system page
     * (the prompt, or the app's settings when Android refuses to ask again).
     */
    fun onActivityResumed() {
        val parked = parkedAction
        if (parked != null) {
            if (SystemPermissions.anyGranted(app, parked.gate)) {
                parkedAction = null
                permissionTimeoutJob?.cancel()
                permissionTimeoutJob = null
                _ui.update { it.copy(permissionPrompt = null) }
                executeDeviceAction(parked.frameId, parked.params, retry = true)
            } else {
                updatePromptBlocked()
            }
            return
        }
        val prompt = _ui.value.permissionPrompt ?: return
        if (SystemPermissions.anyGranted(app, prompt.permissions)) {
            _ui.update {
                it.copy(
                    permissionPrompt = null,
                    notice = app.getString(R.string.permission_granted_notice, prompt.permissionName),
                )
            }
        } else {
            updatePromptBlocked()
        }
    }

    /** "Ne sad": the agent is told the action did not run, and the card goes away. */
    fun dismissPermissionPrompt() {
        val prompt = _ui.value.permissionPrompt
        val parked = parkedAction
        parkedAction = null
        permissionTimeoutJob?.cancel()
        permissionTimeoutJob = null
        _ui.update { it.copy(permissionPrompt = null) }
        if (parked != null) {
            rpc?.respond(
                parked.frameId,
                jsonObject(
                    "ok" to false,
                    "error" to app.getString(
                        R.string.permission_denied_action,
                        prompt?.permissionName ?: app.getString(R.string.permission_fallback_name),
                    ),
                ),
            )
        }
    }

    private fun parkForPermission(
        frameId: String,
        params: JsonObject,
        result: JsonObject,
        permission: String,
    ) {
        val entry = SystemPermissions.entryFor(permission)
        val blocked = entry != null &&
            SystemPermissions.wasAsked(app, permission) &&
            shouldShowRationale?.invoke(permission) == false
        _ui.update {
            it.copy(
                permissionPrompt = PermissionPrompt(
                    permissionName = SystemPermissions.label(app, permission),
                    purpose = SystemPermissions.purpose(app, permission),
                    permissions = entry?.permissions ?: listOf(permission),
                    blocked = blocked,
                ),
            )
        }
        if (blocked) {
            // Android will not show its dialog again: answer now and leave the card as a
            // pointer to the app's settings page, where the switch actually lives.
            rpc?.respond(frameId, result)
            return
        }
        parkedAction = ParkedAction(frameId, params, entry?.permissions ?: listOf(permission))
        permissionTimeoutJob?.cancel()
        permissionTimeoutJob = scope.launch {
            delay(PERMISSION_WAIT_MS)
            val parked = parkedAction ?: return@launch
            parkedAction = null
            _ui.update {
                it.copy(
                    permissionPrompt = null,
                    notice = app.getString(R.string.permission_action_expired),
                )
            }
            rpc?.respond(parked.frameId, result)
        }
    }

    /** Keeps the card's wording honest after a deny, a "don't ask again" or a settings trip. */
    private fun updatePromptBlocked() {
        val prompt = _ui.value.permissionPrompt ?: return
        if (SystemPermissions.anyGranted(app, prompt.permissions)) return
        val permission = prompt.permissions.firstOrNull() ?: return
        val blocked = SystemPermissions.wasAsked(app, permission) &&
            shouldShowRationale?.invoke(permission) == false
        if (blocked != prompt.blocked) {
            _ui.update { it.copy(permissionPrompt = prompt.copy(blocked = blocked)) }
        }
    }

    private fun describeDeviceAction(params: JsonObject): String {
        val action = DeviceActionCatalog.canonical(params.str("action"))
        val target = listOf(
            "url", "query", "text", "name", "number", "contact_name", "app_name",
            "time", "title", "path", "package", "destination", "address", "command",
        ).firstNotNullOfOrNull { key -> params.str(key).trim().takeIf { it.isNotBlank() } }.orEmpty()
        val label = DeviceActionCatalog.find(action)?.let { app.getString(it.labelRes) } ?: action
        return if (target.isBlank()) {
            label
        } else {
            app.getString(R.string.device_action_target, label, target)
        }
    }

    // ── Server -> client files ─────────────────────────────────────────────

    /**
     * The agent produced a file on the server and asked the phone to take it
     * (`file.send`). The bytes come over the authenticated REST API, never the
     * socket, so multi-megabyte PDFs and photos do not stall the gateway link.
     */
    private fun receiveFile(request: GatewayRequest) {
        val params = request.params
        val serverPath = params.str("path")
        val downloadPath = params.str("download_path")
        val file = FileTransfer(
            name = params.str("name").ifBlank {
                serverPath.substringAfterLast('/').ifBlank {
                    app.getString(R.string.file)
                }
            },
            mimeType = params.str("mime").ifBlank { "application/octet-stream" },
            size = params.long("size"),
            serverPath = serverPath,
            downloadPath = downloadPath,
            caption = params.str("caption"),
        )
        val client = rest
        if (client == null || downloadPath.isBlank()) {
            rpc?.respond(
                request.id,
                jsonObject(
                    "ok" to false,
                    "error" to app.getString(R.string.server_connection_not_open),
                ),
            )
            return
        }
        val messageId = UUID.randomUUID().toString()
        _ui.update {
            it.copy(
                homeMessages = it.homeMessages + ChatMessage(
                    id = messageId,
                    role = MessageRole.FILE,
                    text = file.caption,
                    file = file,
                ),
                notice = app.getString(R.string.file_arriving, file.name),
            )
        }
        AppLog.add("file.send <- ${file.name} (${file.size} B)")
        startFileDownload(messageId, file, client, request.id)
    }

    /** Retry from the failed card; no live server request is waiting for this answer. */
    fun retryFile(messageId: String) {
        val message = _ui.value.homeMessages.firstOrNull { it.id == messageId } ?: return
        val file = message.file ?: return
        val client = rest ?: return
        updateFileMessage(messageId) {
            it.copy(state = FileTransferState.DOWNLOADING, error = null)
        }
        startFileDownload(messageId, file, client, requestId = null)
    }

    private fun startFileDownload(
        messageId: String,
        file: FileTransfer,
        client: HermesRest,
        requestId: String?,
    ) {
        scope.launch {
            try {
                val url = client.fileDownloadUrl(file.downloadPath)
                    ?: throw IllegalStateException(
                        app.getString(R.string.file_outside_origin),
                    )
                val saved = FileInbox.download(
                    app,
                    client.client,
                    url,
                    IncomingFile(
                        serverPath = file.serverPath,
                        downloadPath = file.downloadPath,
                        name = file.name,
                        mimeType = file.mimeType,
                        size = file.size,
                        caption = file.caption,
                    ),
                )
                updateFileMessage(messageId) {
                    it.copy(
                        name = saved.name,
                        size = saved.size,
                        state = FileTransferState.READY,
                        localUri = saved.uri.toString(),
                        location = saved.location,
                        error = null,
                    )
                }
                FileNotifier.notify(app, saved)
                AppLog.add("file.send -> ${saved.location}")
                if (requestId != null) {
                    rpc?.respond(
                        requestId,
                        jsonObject(
                            "ok" to true,
                            "name" to saved.name,
                            "size" to saved.size,
                            "saved_to" to saved.location,
                            "mime" to file.mimeType,
                        ),
                    )
                }
            } catch (error: Exception) {
                val message = humanError(error)
                AppLog.add("file.send failed: $message")
                updateFileMessage(messageId) {
                    it.copy(state = FileTransferState.FAILED, error = message)
                }
                if (requestId != null) {
                    rpc?.respond(requestId, jsonObject("ok" to false, "error" to message))
                } else {
                    _ui.update {
                        it.copy(error = app.getString(R.string.file_not_downloaded, message))
                    }
                }
            }
        }
    }

    private fun updateFileMessage(messageId: String, transform: (FileTransfer) -> FileTransfer) {
        _ui.update { state ->
            val message = state.homeMessages.firstOrNull { it.id == messageId } ?: return@update state
            val file = message.file ?: return@update state
            state.copy(
                homeMessages = state.homeMessages.replace(messageId) { it.copy(file = transform(file)) },
            )
        }
    }

    fun approve(choice: String) {
        val prompt = _ui.value.approval ?: return
        rpc?.respond(prompt.frameId, jsonObject("choice" to choice))
        _ui.update { it.copy(approval = null) }
    }

    fun answerClarify(answers: Map<String, String?>) {
        val prompt = _ui.value.clarify ?: return
        val payload = buildJsonObject {
            val map = buildJsonObject {
                answers.forEach { (key, value) ->
                    put(key, if (value.isNullOrBlank()) JsonNull else JsonPrimitive(value))
                }
            }
            put("answers", map)
        }
        rpc?.respond(prompt.frameId, payload)
        _ui.update { it.copy(clarify = null) }
    }

    fun dismissRequest() {
        val approval = _ui.value.approval
        if (approval != null) approve("deny")
        val clarify = _ui.value.clarify
        if (clarify != null) {
            rpc?.respond(clarify.frameId, jsonObject())
            _ui.update { it.copy(clarify = null) }
        }
    }

    // ── Settings / onboarding ─────────────────────────────────────────────

    fun openSettings() = _ui.update { it.copy(showSettings = true) }

    fun openActionPermissions() = _ui.update { it.copy(showActionPermissions = true) }

    fun closeActionPermissions() = _ui.update { it.copy(showActionPermissions = false) }

    /** Persist one row of the Allow/Confirm/Deny matrix. */
    fun setActionPolicy(action: String, policy: String) {
        val canonical = DeviceActionCatalog.canonical(action)
        val wire = ActionPolicy.fromWire(policy)?.wire ?: return
        val updated = settingsStore.current.copy(
            actionPolicies = settingsStore.current.actionPolicies + (canonical to wire),
        )
        settingsStore.save(updated)
        _ui.update { it.copy(settings = updated) }
        AppLog.add("action policy: $canonical=$wire")
    }

    fun closeSettings() = _ui.update { it.copy(showSettings = false) }

    fun openOnboarding() = _ui.update { it.copy(showOnboarding = true, showSettings = false) }

    /** Leave the setup screen without saving (e.g. a notification opened a job over it). */
    fun closeOnboarding() = _ui.update { it.copy(showOnboarding = false) }

    fun clearError() = _ui.update { it.copy(error = null, notice = null) }

    fun voiceComingSoon() = _ui.update {
        it.copy(notice = app.getString(R.string.voice_mode_coming_soon))
    }

    /**
     * The chat banner's „Uključi" on „Hey Hermes nije uključen": it turns the wake word on. It does
     * not touch hands-free — the two switches are separate, and enabling one must never quietly
     * enable the other.
     */
    fun enableWakeWord() {
        val updated = settingsStore.current.copy(
            wakeWordEnabled = true,
            hasCompletedOnboarding = true,
        )
        applyVoiceSettings(updated)
        _ui.update {
            it.copy(notice = app.getString(R.string.wake_word_enabled))
        }
    }

    fun startVoiceService() {
        HermesService.start(app)
        _ui.update { it.copy(notice = app.getString(R.string.voice_service_started)) }
    }

    /** Save credentials + apply the Hands-free toggle without leaving Settings. */
    fun applyVoiceSettings(settings: AppSettings) {
        val completed = settings.copy(hasCompletedOnboarding = true)
        settingsStore.save(completed)
        androidTts.selectVoice(completed.androidTtsVoice)
        _ui.update { it.copy(settings = completed, configured = completed.isConfigured) }
        HermesService.applySettings(app, completed)
    }

    /** Record a short sample, send it to Hermes STT and show the transcript in diagnostics. */
    fun testMicrophone() {
        val client = rest
        if (client == null || rpc?.isReady() != true) {
            _ui.update { it.copy(error = app.getString(R.string.not_connected_test_settings)) }
            return
        }
        voiceJob?.cancel()
        voiceJob = scope.launch {
            try {
                HermesService.stop(app)
                delay(400)
                VoiceDiagnostics.update {
                    it.copy(lastMicTest = app.getString(R.string.recording_6s), lastError = null)
                }
                _ui.update { it.copy(voiceState = "listening", error = null) }
                val wav = recorder.recordFixed(6_000)
                val peak = wavPeak(wav)
                if (peak < 300) {
                    VoiceDiagnostics.update {
                        it.copy(lastMicTest = app.getString(R.string.mic_no_signal_peak, peak))
                    }
                    _ui.update {
                        it.copy(
                            voiceState = "idle",
                            notice = app.getString(R.string.mic_no_signal),
                        )
                    }
                    return@launch
                }
                _ui.update { it.copy(voiceState = "transcribing") }
                val transcript = client.transcribe(wav).trim()
                VoiceDiagnostics.update {
                    it.copy(
                        lastMicTest = "peak=$peak · " + transcript.ifBlank {
                            app.getString(R.string.nothing_recognized)
                        },
                    )
                }
                _ui.update {
                    it.copy(
                        voiceState = "idle",
                        notice = if (transcript.isBlank()) {
                            app.getString(R.string.mic_works_no_stt)
                        } else {
                            app.getString(R.string.stt_test_result, transcript)
                        },
                    )
                }
            } catch (error: Exception) {
                VoiceDiagnostics.update {
                    it.copy(
                        lastMicTest = app.getString(R.string.error),
                        lastError = humanError(error),
                    )
                }
                _ui.update { it.copy(voiceState = "idle", error = humanError(error)) }
            } finally {
                HermesService.applySettings(app, settingsStore.current)
            }
        }
    }

    /** Record one sample and run the exact on-device KWS model over it. */
    fun testWakeWord() {
        voiceJob?.cancel()
        voiceJob = scope.launch {
            try {
                HermesService.stop(app)
                delay(400)
                VoiceDiagnostics.update {
                    it.copy(lastDetection = app.getString(R.string.listening_6s), lastError = null)
                }
                _ui.update { it.copy(voiceState = "listening", error = null) }
                val wav = recorder.recordFixed(6_000)
                val peak = wavPeak(wav)
                _ui.update { it.copy(voiceState = "thinking") }
                if (peak < 300) {
                    val message = app.getString(R.string.mic_no_signal_peak_short, peak)
                    VoiceDiagnostics.update {
                        it.copy(lastDetection = message)
                    }
                    _ui.update {
                        it.copy(voiceState = "idle", notice = message)
                    }
                    return@launch
                }
                val pcm = wavToPcm(wav)
                val detector = WakeWordDetector(app)
                val initialized = detector.initialize()
                val keyword = if (initialized) detector.detectPcm(pcm) else null
                detector.release()
                VoiceDiagnostics.update {
                    it.copy(
                        lastDetection = keyword ?: if (initialized) {
                            app.getString(R.string.wake_not_recognized_try_english)
                        } else {
                            app.getString(R.string.kws_model_not_loaded)
                        },
                    )
                }
                _ui.update {
                    it.copy(
                        voiceState = "idle",
                        notice = if (keyword != null) {
                            app.getString(R.string.wake_word_recognized, keyword)
                        } else {
                            app.getString(R.string.wake_word_not_recognized)
                        },
                    )
                }
            } catch (error: Exception) {
                VoiceDiagnostics.update { it.copy(lastError = humanError(error)) }
                _ui.update { it.copy(voiceState = "idle", error = humanError(error)) }
            } finally {
                HermesService.applySettings(app, settingsStore.current)
            }
        }
    }

    private fun wavPeak(wav: ByteArray): Int {
        val offset = if (wav.size > 44) 44 else 0
        var peak = 0
        var i = offset
        while (i + 1 < wav.size) {
            val value = ((wav[i].toInt() and 0xFF) or (wav[i + 1].toInt() shl 8)).toShort().toInt()
            peak = maxOf(peak, kotlin.math.abs(value))
            i += 2
        }
        return peak
    }

    private fun wavToPcm(wav: ByteArray): ShortArray {
        val offset = if (wav.size > 44) 44 else 0
        val count = (wav.size - offset) / 2
        val shorts = ShortArray(count)
        ByteBuffer.wrap(wav, offset, count * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
            .get(shorts)
        return shorts
    }

    // ── App update ─────────────────────────────────────────────────────────

    fun checkForUpdates() {
        // A -PwithUpdater=false build has no channel: never poll and never show update state.
        if (!BuildConfig.UPDATE_ENABLED) return
        if (_ui.value.update.checking || _ui.value.update.downloading) return
        val channel = settingsStore.current.updateChannel
        _ui.update {
            it.copy(
                update = it.update.copy(
                    checking = true,
                    error = null,
                    outcome = null,
                    channelVersionName = null,
                    channelVersionCode = null,
                    available = null,
                ),
            )
        }
        scope.launch {
            try {
                val result = Updater.check(app, BuildConfig.VERSION_CODE, channel)
                _ui.update {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            available = result.info,
                            outcome = result.outcome,
                            channelVersionName = result.versionName,
                            channelVersionCode = result.versionCode,
                            error = null,
                        ),
                    )
                }
            } catch (error: Exception) {
                AppLog.add("update check failed: ${error.message}")
                _ui.update {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            error = error.message
                                ?: app.getString(R.string.update_check_failed),
                        ),
                    )
                }
            }
        }
    }

    /** Persist the chosen channel and drop the previous channel's check, so "Na kanalu" is —. */
    fun setUpdateChannel(channel: UpdateChannel) {
        if (!BuildConfig.UPDATE_ENABLED) return
        val updated = settingsStore.current.copy(updateChannel = channel)
        settingsStore.save(updated)
        _ui.update {
            it.copy(
                settings = updated,
                update = it.update.copy(
                    checking = false,
                    available = null,
                    outcome = null,
                    channelVersionName = null,
                    channelVersionCode = null,
                    error = null,
                ),
            )
        }
    }

    fun installUpdate() {
        if (!BuildConfig.UPDATE_ENABLED) return
        val info = _ui.value.update.available ?: return
        if (_ui.value.update.downloading) return
        if (!app.packageManager.canRequestPackageInstalls()) {
            _ui.update {
                it.copy(notice = app.getString(R.string.allow_install_from_hermes))
            }
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(intent) }.onFailure {
                runCatching {
                    app.startActivity(
                        Intent(Settings.ACTION_SECURITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            return
        }
        _ui.update {
            it.copy(
                update = it.update.copy(
                    downloading = true,
                    progress = 0f,
                    error = null,
                ),
            )
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Updater.downloadAndInstall(app, info) { progress ->
                        _ui.update { it.copy(update = it.update.copy(progress = progress)) }
                    }
                }
                _ui.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = null,
                            available = null,
                            outcome = null,
                            channelVersionName = null,
                            channelVersionCode = null,
                        ),
                        notice = app.getString(R.string.installer_opened),
                    )
                }
            } catch (error: Exception) {
                AppLog.add("update download failed: ${error.message}")
                _ui.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = null,
                            error = error.message
                                ?: app.getString(R.string.update_download_failed),
                        ),
                    )
                }
            }
        }
    }

    fun saveSettings(settings: AppSettings) {
        val completed = settings.copy(hasCompletedOnboarding = true)
        settingsStore.save(completed)
        androidTts.selectVoice(completed.androidTtsVoice)
        HermesService.applySettings(app, completed)
        _ui.update {
            it.copy(
                settings = completed,
                showOnboarding = false,
                showSettings = false,
                onboardingResult = null,
                configured = completed.isConfigured,
            )
        }
        connect()
    }

    fun updateLocalSettings(settings: AppSettings) {
        _ui.update { it.copy(settings = settings) }
    }

    fun testConnection(settings: AppSettings) {
        scope.launch {
            _ui.update { it.copy(onboardingBusy = true, onboardingResult = null) }
            val result = runCatching {
                val probe = HermesRest(app, settings)
                probe.ensureAuthenticated()
                val me = probe.me()
                val ticket = probe.wsTicket()
                handshake(probe, ticket)
                app.getString(
                    R.string.connected_as,
                    me.str("user_id").ifBlank { settings.username },
                )
            }
            _ui.update {
                it.copy(
                    onboardingBusy = false,
                    onboardingResult = result.getOrElse { error -> humanError(error) },
                    onboardingOk = result.isSuccess,
                )
            }
        }
    }

    private suspend fun handshake(rest: HermesRest, ticket: String) = withTimeout(25_000) {
        val ready = CompletableDeferred<Unit>()
        var socket: WebSocket? = null
        socket = rest.client.newWebSocket(
            Request.Builder().url(rest.webSocketUrl(ticket)).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val type = runCatching {
                        HermesJson.parseToJsonElement(text).jsonObject
                            .obj("params")?.str("type")
                    }.getOrNull()
                    if (type == "gateway.ready") ready.complete(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    ready.completeExceptionally(t)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!ready.isCompleted) {
                        ready.completeExceptionally(
                            IllegalStateException(
                                reason.ifBlank { app.getString(R.string.ws_closed) },
                            ),
                        )
                    }
                }
            },
        )
        try {
            ready.await()
        } finally {
            socket.close(1000, "test done")
        }
    }

    fun logout() {
        val client = rest
        stopRpc()
        // A thread (and the snapshot behind it) belongs to the session being logged out of.
        homeSnapshot = null
        threadJob?.cancel()
        scope.launch {
            runCatching { client?.clearSession() }
            settingsStore.clearCredentials()
            sessionsLoaded = false
            wasReady = false
            _ui.value = HermesUiState(
                settings = settingsStore.current,
                configured = false,
                showOnboarding = true,
                showSettings = false,
                account = settingsStore.current.username,
            )
        }
    }

    private fun humanError(error: Throwable): String {
        val raw = error.message ?: error::class.java.simpleName
        return when {
            raw.contains("active turn lease", ignoreCase = true) ||
                raw.contains("turn lease", ignoreCase = true) ->
                app.getString(R.string.telegram_busy)
            error is ApiError -> error.message ?: app.getString(R.string.server_error)
            else -> raw
        }
    }

    private companion object {
        const val MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024

        /**
         * The `Test · <yyyy-MM-dd HH:mm>` stamp a debug launch titles its throwaway session with.
         * Numeric fields only, with an ASCII-digit locale: the title is a marker, not prose.
         */
        val TEST_SESSION_STAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

        /** Nine backoff waits (1+2+4+8+15×5 ≈ 90 s) before the error is shown. */
        const val MAX_CONNECT_ATTEMPTS = 10

        /** No event at all for this long means the turn is gone (tools may run for minutes). */
        const val TURN_SILENCE_TIMEOUT_MS = 10 * 60_000L

        /** Lets an interim message.complete re-arm the running turn before the queue drains. */
        const val QUEUE_DRAIN_DELAY_MS = 400L

        /** How often the session list is refreshed so a parked job is noticed (see startJobPoll). */
        const val JOB_POLL_INTERVAL_MS = 60_000L

        /** Gateway error code for a transcript over `sessions.max_resume_messages` (resume too large). */
        const val RESUME_TOO_LARGE_CODE = 4130

        /** How many messages one page of the REST transcript holds. */
        const val HISTORY_PAGE_SIZE = 50

        /**
         * The gateway's `device.action` waits 35 s; hold the frame a little less so the
         * agent gets the permission answer rather than its own timeout.
         */
        const val PERMISSION_WAIT_MS = 30_000L
    }

    fun shutdown() {
        androidStt.destroy()
        recorder.cancel()
        tts.stop()
        androidTts.shutdown()
        stopRpc()
        networkCallback?.let { callback ->
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
        }
        networkCallback = null
        scope.cancel()
    }
}

private fun List<ChatMessage>.replace(id: String, transform: (ChatMessage) -> ChatMessage): List<ChatMessage> =
    map { if (it.id == id) transform(it) else it }
