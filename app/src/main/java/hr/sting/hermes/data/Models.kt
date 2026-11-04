package hr.sting.hermes.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.UUID
import kotlin.math.abs

enum class MessageRole { USER, ASSISTANT, TOOL, SYSTEM, FILE }

/**
 * Where a user message came from, so an unexpected bubble in the transcript is answerable at a
 * glance ("I never wrote that"). Stored nowhere: the gateway does not keep a per-message provenance,
 * so anything read back over REST or replayed by `session.resume` is [UNKNOWN].
 */
enum class MessageOrigin { UNKNOWN, TYPED, VOICE, QUEUED, THREAD }

enum class FileTransferState { DOWNLOADING, READY, FAILED }

/**
 * A file Hermes pushed to the phone (`file.send` server request). The bytes are
 * fetched over the authenticated HTTP API and stored in Downloads; [localUri]
 * is the content:// or FileProvider:// URI the card opens and shares.
 */
data class FileTransfer(
    val name: String,
    val mimeType: String,
    val size: Long,
    val serverPath: String,
    val downloadPath: String,
    val caption: String = "",
    val state: FileTransferState = FileTransferState.DOWNLOADING,
    val localUri: String? = null,
    val location: String? = null,
    val error: String? = null,
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val text: String = "",
    val reasoning: String = "",
    val toolName: String? = null,
    val toolContext: String? = null,
    val toolResult: String? = null,
    val toolDone: Boolean = false,
    val streaming: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val rowId: Long? = null,
    val file: FileTransfer? = null,
    /**
     * How this message was submitted. Only a message this app created knows: history read over REST
     * and a resumed transcript carry the default [MessageOrigin.UNKNOWN], which renders no label.
     */
    val origin: MessageOrigin = MessageOrigin.UNKNOWN,
    /**
     * A gateway-injected event (a background process or delegation completion) that re-entered the
     * conversation as a role=user turn so the agent would wake up. It is not something the user
     * wrote: it stays in the list — the agent's continuation depends on it — but it renders as a
     * quiet system row instead of a user bubble.
     */
    val internal: Boolean = false,
)

enum class AttachmentKind { IMAGE, PDF, FILE }

data class PendingAttachment(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mimeType: String,
    val bytes: ByteArray,
    val kind: AttachmentKind,
)

/**
 * A message typed while a turn was running. It waits in [HermesUiState.queued] and
 * goes out when the turn ends. The attachments are snapshotted with the text so the
 * composer can be cleared straight away for the next message.
 */
data class QueuedMessage(
    val text: String,
    val attachments: List<PendingAttachment> = emptyList(),
)

/**
 * A job thread is a session whose title is "⚙ <job> · <thread>", e.g. "⚙ Tetris · razvoj".
 * The marker is the only thing that groups a thread under its job; [JOB_SEPARATOR] splits the
 * two names. A session without the marker is an ordinary conversation.
 */
const val JOB_MARKER = "⚙ "
const val JOB_SEPARATOR = " · "

/**
 * Appended to a thread's title by the `hermes-job` wrapper when it ran that thread through the
 * OpenCode CLI instead of Hermes: "⚙ Tetris · razvoj [opencode]". The suffix is the wrapper's
 * mark, never part of the thread's name, so it is parsed out into [JobThreadTitle.engine].
 */
const val JOB_ENGINE_SUFFIX = " [opencode]"

/** The engine mark a thread title can carry; a plain Hermes run has none. */
const val ENGINE_OPENCODE = "opencode"

/** A session title split into its job and thread halves, plus the engine that ran it. */
data class JobThreadTitle(val job: String, val thread: String?, val engine: String? = null) {
    /** "Tetris · razvoj" — the title without the marker and without the engine mark. */
    val display: String get() = if (thread.isNullOrBlank()) job else job + JOB_SEPARATOR + thread
}

/**
 * "⚙ Tetris · razvoj" → job "Tetris", thread "razvoj", no engine;
 * "⚙ Tetris · razvoj [opencode]" → the same names plus engine "opencode";
 * null for an ordinary conversation.
 */
fun parseJobThreadTitle(title: String): JobThreadTitle? {
    val trimmed = title.trim()
    if (!trimmed.startsWith(JOB_MARKER)) return null
    var rest = trimmed.removePrefix(JOB_MARKER).trim()
    if (rest.isEmpty()) return null
    // The engine suffix comes off before the split, so neither half can carry it.
    var engine: String? = null
    if (rest.endsWith(JOB_ENGINE_SUFFIX, ignoreCase = true)) {
        rest = rest.dropLast(JOB_ENGINE_SUFFIX.length).trim()
        engine = ENGINE_OPENCODE
    }
    if (rest.isEmpty()) return null
    // Split on the FIRST separator: a thread name may itself contain " · ".
    val split = rest.indexOf(JOB_SEPARATOR)
    val job = (if (split < 0) rest else rest.substring(0, split)).trim()
    if (job.isEmpty()) return null
    val thread = if (split < 0) null else rest.substring(split + JOB_SEPARATOR.length).trim()
    return JobThreadTitle(job = job, thread = thread?.takeIf { it.isNotEmpty() }, engine = engine)
}

data class SessionRow(
    val id: String,
    val title: String,
    val preview: String,
    val startedAt: Double,
    val messageCount: Int,
    val source: String,
    val endedAt: Double? = null,
    /** Epoch seconds of the last activity the gateway saw; null when the row carries none. */
    val lastActivityAt: Double? = null,
    /** "⚙ Tetris · razvoj" → "Tetris"; null for an ordinary conversation. */
    val jobName: String? = null,
    /** "⚙ Tetris · razvoj" → "razvoj"; null when the title carries no thread name. */
    val threadName: String? = null,
    /**
     * The engine that executed this thread: "opencode" when the title carried
     * [JOB_ENGINE_SUFFIX]; null for a plain Hermes run. Display only — the app never writes it
     * back into a title.
     */
    val engine: String? = null,
    /**
     * A job session the app shows as working: its row is open AND it saw activity within
     * [ACTIVE_WINDOW_SECONDS]. Decided once, in [toSessionRow], because the job poll only
     * republishes a list whose rows differ — a clock read inside a getter would leave a job that
     * went quiet painted "running" for as long as nothing else about the list changed.
     */
    val running: Boolean = false,
    /**
     * Status read from an `[opencode]` thread's marker messages; null for every other thread or
     * when the marker text was not available. [JobStatus] wins over [running]'s activity rule.
     */
    val jobStatus: JobStatus? = null,
    /** The thread's last message text when the caller read it (REST or a hydrated transcript). */
    val lastMessageText: String? = null,
) {
    /** A job thread (by title marker) or a headless run, not a conversation the user started. */
    val isJob: Boolean get() = jobName != null || source.lowercase() in JOB_SOURCES

    /** The job parked on a question (its last message carries the DECISION: line). */
    val needsDecision: Boolean
        get() = when (jobStatus) {
            JobStatus.NEEDS_DECISION -> true
            JobStatus.RUNNING, JobStatus.DONE, JobStatus.FAILED -> false
            null -> isJob && preview.contains("DECISION:")
        }

    /** The title without the marker: "Tetris · razvoj". */
    val displayTitle: String
        get() {
            val job = jobName ?: return title
            val thread = threadName
            return if (thread.isNullOrBlank()) job else job + JOB_SEPARATOR + thread
        }

    companion object {
        /** A job quiet for this long is finished: a CLI run never closes its own row. */
        const val ACTIVE_WINDOW_SECONDS = 300.0

        /** True when [lastActivityAt] lies inside [ACTIVE_WINDOW_SECONDS] before [nowSeconds]. */
        fun isActive(lastActivityAt: Double?, nowSeconds: Double): Boolean =
            lastActivityAt != null && nowSeconds - lastActivityAt <= ACTIVE_WINDOW_SECONDS

        // Sessions started outside the phone: a CLI job run (`hermes chat -q --source cli`,
        // which the gateway stores as "local"), a kanban worker, or a headless oneshot run.
        // The phone's own chats are "mobile", the TUI's are "tui".
        val JOB_SOURCES = setOf("local", "cli", "kanban", "oneshot", "tool")
    }
}

/**
 * The row with [newTitle] applied and its job halves re-parsed the way [toSessionRow] does them:
 * the `⚙ ` marker in the title, not the call site, decides whether a row groups under a job.
 */
fun SessionRow.withTitle(newTitle: String): SessionRow {
    val title = newTitle.trim()
    val parsed = parseJobThreadTitle(title)
    return copy(
        title = title,
        jobName = parsed?.job,
        threadName = parsed?.thread,
        engine = parsed?.engine,
    )
}

/** What a job as a whole is doing, loudest thread first: a parked thread outranks a busy one. */
enum class JobState { RUNNING, NEEDS_DECISION, IDLE, FAILED }

/**
 * One job and the threads (sessions) that run under it.
 *
 * Threads are separate sessions so a job can work in one while the user talks in another; the
 * drawer shows one row per job, the job screen lists the threads. The group is as loud as its
 * loudest thread: running if any thread runs, needsDecision if any thread is parked.
 */
data class JobGroup(
    /** Stable identity: the job name, or "session:<id>" for a job with no ⚙ marker. */
    val key: String,
    val name: String,
    val threads: List<SessionRow>,
) {
    val running: Boolean get() = threads.any { it.running }

    val needsDecision: Boolean get() = threads.any { it.needsDecision }

    /** True when a thread the wrapper reported as failed is the loudest finished state. */
    val failed: Boolean get() = threads.any { it.jobStatus == JobStatus.FAILED }

    /** The one word the drawer shows for the job. */
    val state: JobState get() = when {
        needsDecision -> JobState.NEEDS_DECISION
        running -> JobState.RUNNING
        failed -> JobState.FAILED
        else -> JobState.IDLE
    }

    /** The thread that summarises the job: the most recently started one. */
    val newest: SessionRow? get() = threads.maxByOrNull { it.startedAt }

    /**
     * The engine that ran [newest] — the thread this row previews — or null when that thread is a
     * plain Hermes run. Derived, never stored: a job's threads can be executed by different engines.
     */
    val engine: String? get() = newest?.engine

    /** Start stamp of the newest thread, used to order the jobs. */
    val lastActivity: Double get() = newest?.startedAt ?: 0.0
}

/**
 * Buckets the job rows of a session list into their jobs: newest job first, each job's threads
 * newest first. A ⚙ title joins its job; a job without the marker (a bare CLI run) is its own.
 */
fun groupJobs(rows: List<SessionRow>): List<JobGroup> {
    val buckets = LinkedHashMap<String, MutableList<SessionRow>>()
    for (row in rows) {
        if (!row.isJob) continue
        buckets.getOrPut(row.jobName ?: "id:" + row.id) { mutableListOf() }.add(row)
    }
    return buckets
        .map { (key, threads) ->
            val ordered = threads.sortedByDescending { it.startedAt }
            JobGroup(
                key = key,
                // A markerless job has no name of its own: its title is the best label there is.
                name = ordered.first().jobName ?: ordered.first().title,
                threads = ordered,
            )
        }
        .sortedByDescending { it.lastActivity }
}

data class ClarifyQuestion(
    val qid: String,
    val question: String,
    val choices: List<String>,
    val multiSelect: Boolean,
)

data class ApprovalPrompt(
    val frameId: String,
    val requestId: String,
    val command: String,
    val description: String,
    val choices: List<String>,
    val allowSession: Boolean,
    val allowPermanent: Boolean,
)

data class ClarifyPrompt(
    val frameId: String,
    val questions: List<ClarifyQuestion>,
)

/**
 * A device action the agent asked for (call, SMS, alarm, URL, app launch…).
 * It is only executed after the user taps "Dopusti" unless confirmations are
 * disabled in Settings.
 */
data class DeviceActionPrompt(
    val frameId: String,
    val action: String,
    val description: String,
    val params: JsonObject,
)

/**
 * A device action parked because Android has not granted a runtime permission.
 * "Allow" asks for the permission; granting it re-runs the action once.
 */
data class PermissionPrompt(
    /** Human name of the permission, e.g. "Kontakti" — never the android.permission.* id. */
    val permissionName: String,
    /** What the app needs it for, shown under the name. */
    val purpose: String,
    /** Permissions requested together (fine + coarse location are one ask). */
    val permissions: List<String>,
    /** Android will no longer show its prompt: the grant has to happen in app settings. */
    val blocked: Boolean = false,
)

/**
 * MainActivity owns the only `RequestPermission` launcher; a screen asks the
 * controller, which publishes this event and asks the permissions in sequence.
 */
data class PermissionRequestEvent(
    val id: Long,
    val permissions: List<String>,
)

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val changelog: List<String> = emptyList(),
    val sha256: String? = null,
)

/** How the channel build compares with the one installed. Equal is a real answer, not silence. */
enum class UpdateOutcome { NEWER, SAME, OLDER }

fun updateOutcome(installedVersionCode: Int, channelVersionCode: Int): UpdateOutcome = when {
    channelVersionCode > installedVersionCode -> UpdateOutcome.NEWER
    channelVersionCode < installedVersionCode -> UpdateOutcome.OLDER
    else -> UpdateOutcome.SAME
}

/**
 * What a check found on the selected channel. [info] is set only for [UpdateOutcome.NEWER],
 * because only a newer build can be installed; the version fields are always filled so Settings
 * can say which build the channel currently serves.
 */
data class UpdateCheck(
    val outcome: UpdateOutcome,
    val versionName: String,
    val versionCode: Int,
    val info: UpdateInfo? = null,
)

/**
 * A job thread opened on top of the home conversation.
 *
 * The thread is its own session with its own transcript: the home conversation stays in
 * [HermesUiState.homeMessages] (what the main chat and the orb render) and the thread lives here,
 * so opening a job never costs the conversation the user was having. [draft] is the thread's own
 * composer text — the home chat keeps its [HermesUiState.input] untouched while the thread is open.
 */
data class ThreadState(
    /** Durable id of the thread's session; what the notification extra carries. */
    val storedId: String,
    /** Runtime id the turn is submitted to; null until the lazy resume lands. */
    val runtimeId: String? = null,
    /** The session's title, "⚙ Tetris · razvoj" — the top bar of the thread view. */
    val title: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val running: Boolean = false,
    /** The thread's own composer text, never the home chat's. */
    val draft: String = "",
    /** True while the lazy resume (and its REST hydration) is in flight. */
    val loading: Boolean = false,
    /** How many messages of the stored transcript this view has fetched, newest page included. */
    val historyLoaded: Int = 0,
    /** True while the REST transcript has older messages this view has not fetched yet. */
    val hasMore: Boolean = false,
    /** True while the previous page is being fetched. */
    val loadingOlder: Boolean = false,
    /** True while a pull-to-refresh re-read of the newest page is in flight. */
    val refreshing: Boolean = false,
    /** The transcript could not be read: the screen says so instead of looking empty. */
    val historyFailed: Boolean = false,
)

/**
 * Where leaving an open job thread lands.
 *
 * [SHEET] means the thread was picked from a job's own thread list, so back returns to that list;
 * [DRAWER] means it was picked in the sessions drawer, so back reopens the drawer on the section
 * and scroll it was left at; [CHAT] means it was opened from anywhere else (a notification, a
 * deep link), so back returns to the conversation the user was in.
 *
 * This is the single decision every entry point passes at its call site — the screens never carry
 * a "came from me" flag of their own.
 */
enum class ThreadReturn { CHAT, SHEET, DRAWER }

/**
 * The list a closed thread leaves on screen.
 *
 * [openJob] is the job whose thread list is shown again (the job that was open behind the thread);
 * [drawerOpen] asks the chat for the sessions drawer. Both are false/null for a thread opened
 * from the chat or a notification, whose back must land on the conversation itself.
 */
data class ListReturn(val openJob: String? = null, val drawerOpen: Boolean = false)

/**
 * Decide which list — the job's thread list, the sessions drawer, or none — is revealed when a
 * thread opened from [returnTo] closes. A [ThreadReturn.SHEET] without an open job cannot restore
 * a list, so it falls back to the chat.
 */
fun listToReturnTo(
    returnTo: ThreadReturn,
    openJob: String?,
    drawerOpen: Boolean = false,
): ListReturn = when (returnTo) {
    ThreadReturn.CHAT -> ListReturn()
    // The job sheet can sit on top of the drawer, so both levels are restored: back from the thread
    // lands on the job's thread list, and back from there reveals the drawer it was opened from.
    ThreadReturn.SHEET -> ListReturn(openJob = openJob, drawerOpen = drawerOpen)
    ThreadReturn.DRAWER -> ListReturn(openJob = openJob, drawerOpen = true)
}

/**
 * What the level under a job's thread list or a plain session reveals when it is left: the sessions
 * drawer it was opened from, or the chat. One level per back press — never straight to the chat
 * because the drawer happened to sit underneath.
 */
fun drawerBackTarget(fromDrawer: Boolean): ListReturn =
    ListReturn(drawerOpen = fromDrawer)

data class UpdateUiState(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progress: Float? = null,
    /** Null before the first check, so Settings can show "—" instead of guessing the channel build. */
    val outcome: UpdateOutcome? = null,
    val channelVersionName: String? = null,
    val channelVersionCode: Int? = null,
    val error: String? = null,
)

data class TtsVoiceOption(
    val id: String,
    val label: String,
    val network: Boolean,
)

data class HermesUiState(
    val settings: AppSettings = AppSettings(),
    val configured: Boolean = false,
    val showOnboarding: Boolean = true,
    val showSettings: Boolean = false,
    val showActionPermissions: Boolean = false,
    val link: LinkState = LinkState.Idle,
    val account: String = "",
    val sessions: List<SessionRow> = emptyList(),
    /** Jobs (headless runs and ⚙ job threads), one entry per job; kept out of the chat list. */
    val jobs: List<JobGroup> = emptyList(),
    /**
     * Console URL per job thread, keyed by the thread's stored session id. Learned from the thread's
     * transcript while it is hydrated ([openCodeConsoleUrl]) so the „OpenCode ↗" chip can still link
     * after the thread was closed — the drawer never holds a thread's messages itself.
     */
    val opencodeLinks: Map<String, String> = emptyMap(),
    val currentRuntimeId: String? = null,
    val currentStoredId: String? = null,
    val title: String = "",
    val model: String = "",
    /** The home conversation: the main chat and the orb render this and never a thread's transcript. */
    val homeMessages: List<ChatMessage> = emptyList(),
    /** How many messages of the home transcript were fetched over REST (0: the resume had them all). */
    val homeHistoryLoaded: Int = 0,
    /** True while the home transcript has older messages the app has not fetched yet. */
    val homeHasMore: Boolean = false,
    /** True while the previous home transcript page is being fetched. */
    val homeLoadingOlder: Boolean = false,
    /** True while a pull-to-refresh re-read of the home transcript is in flight. */
    val homeRefreshing: Boolean = false,
    /** The home transcript could not be read over REST: the chat says so instead of looking empty. */
    val homeHistoryFailed: Boolean = false,
    /** The home chat's composer text; a thread has its own draft in [ThreadState.draft]. */
    val input: String = "",
    val running: Boolean = false,
    /** The job thread opened on top of the home conversation; null on the normal chat. */
    val thread: ThreadState? = null,
    /** Where closing [thread] returns: the list it came from, or the chat. */
    val threadReturn: ThreadReturn = ThreadReturn.CHAT,
    /**
     * The job whose thread list is open over the chat, by [JobGroup.key]; null when it is closed.
     * Kept here rather than in the chat composable so a round-trip into a thread — which replaces
     * that composable — returns to the same list.
     */
    val openJob: String? = null,
    /** The job sheet was opened from the sessions drawer, so closing it reveals the drawer again. */
    val jobFromDrawer: Boolean = false,
    /**
     * A plain conversation was picked in the sessions drawer, so backing out of the chat reopens
     * that drawer before the next back press closes the app's current screen.
     */
    val sessionFromDrawer: Boolean = false,
    /**
     * True while the sessions drawer is open. Kept here for the same reason as [openJob]: a thread
     * picked in the drawer replaces the chat composable, and back must put the drawer back on
     * screen — on the same section and scroll — instead of rebuilding it behind a closed scrim.
     */
    val drawerOpen: Boolean = false,
    val approval: ApprovalPrompt? = null,
    val clarify: ClarifyPrompt? = null,
    val deviceConfirm: DeviceActionPrompt? = null,
    /** The card that asks for a missing Android permission and re-runs the action on grant. */
    val permissionPrompt: PermissionPrompt? = null,
    /** Set for MainActivity's RequestPermission launcher; cleared when the answer is in. */
    val permissionRequest: PermissionRequestEvent? = null,
    val error: String? = null,
    val notice: String? = null,
    val onboardingBusy: Boolean = false,
    val onboardingResult: String? = null,
    val onboardingOk: Boolean = false,
    val voiceState: String = "idle",
    /** True while a start-stop capture is recording; the next tap finishes it. */
    val manualCapture: Boolean = false,
    val lastTurnFromVoice: Boolean = false,
    val partialTranscript: String = "",
    val pendingAttachments: List<PendingAttachment> = emptyList(),
    /** Messages typed while a turn was running; one goes out per finished turn. */
    val queued: List<QueuedMessage> = emptyList(),
    val androidTtsVoices: List<TtsVoiceOption> = emptyList(),
    val update: UpdateUiState = UpdateUiState(),
    /**
     * Incremented when the controller wants the conversation on screen: sending the job bundle
     * closes Settings and asks MainActivity to show the chat, so the user watches the install
     * instead of landing back on the orb.
     */
    val chatRequestVersion: Int = 0,
) {
    val connected: Boolean get() = link is LinkState.Ready

    /** The transcript of the conversation on screen: the open thread's, or the home conversation's. */
    val visibleMessages: List<ChatMessage> get() = thread?.messages ?: homeMessages

    /** The draft of the conversation on screen: a thread has its own, the home chat keeps [input]. */
    val visibleDraft: String get() = thread?.draft ?: input

    /** True while the conversation on screen — home or the open thread — has a turn running. */
    val visibleRunning: Boolean get() = thread?.running ?: running

    /** Older transcript messages of the conversation on screen that are not fetched yet. */
    val visibleHasMore: Boolean get() = thread?.hasMore ?: homeHasMore

    /** True while the previous page of the conversation on screen is being fetched. */
    val visibleLoadingOlder: Boolean get() = thread?.loadingOlder ?: homeLoadingOlder

    /** The transcript of the conversation on screen could not be read over REST. */
    val visibleHistoryFailed: Boolean get() = thread?.historyFailed ?: homeHistoryFailed
}

/**
 * [nowSeconds] is the clock the [SessionRow.running] decision is taken with — one read per list refresh.
 * [lastText] is the thread's last message when the caller already read it; the `[opencode]` marker
 * rule uses it instead of message age.
 */
fun JsonObject.toSessionRow(
    nowSeconds: Double = System.currentTimeMillis() / 1000.0,
    lastText: String? = null,
): SessionRow {
    val title = str("title").ifBlank { "Bez naslova" }
    // "⚙ Tetris · razvoj" is a job thread; any other title is an ordinary conversation.
    val parsed = parseJobThreadTitle(title)
    val source = str("source")
    val endedAt = strOrNull("ended_at")?.toDoubleOrNull()
    // A oneshot/CLI run leaves ended_at NULL forever; the last activity is what says a job is done.
    val lastActivityAt = double("last_activity_at").takeIf { it > 0.0 }
    val isJob = parsed?.job != null || source.lowercase() in SessionRow.JOB_SOURCES
    val status = jobStatusFor(title, lastText, endedAt, lastActivityAt, nowSeconds)
    return SessionRow(
        id = str("id"),
        title = title,
        preview = str("preview"),
        startedAt = double("started_at"),
        messageCount = int("message_count"),
        source = source,
        endedAt = endedAt,
        lastActivityAt = lastActivityAt,
        jobName = parsed?.job,
        threadName = parsed?.thread,
        engine = parsed?.engine,
        running = when (status) {
            JobStatus.RUNNING -> true
            JobStatus.DONE, JobStatus.NEEDS_DECISION, JobStatus.FAILED -> false
            null -> isJob && endedAt == null && SessionRow.isActive(lastActivityAt, nowSeconds)
        },
        jobStatus = status,
        lastMessageText = lastText,
    )
}

/** The row with its last messages read, and its `[opencode]` status re-decided from them. */
fun SessionRow.withLastMessages(lastMessages: List<String>, nowSeconds: Double): SessionRow {
    val status = jobStatusFor(title, lastMessages, endedAt, lastActivityAt, nowSeconds) ?: return this
    // The notification reads the question out of the message that carries it; the newest reply
    // is the best preview when the token parked the job instead of a DECISION line.
    val text = if (status == JobStatus.NEEDS_DECISION) {
        lastMessages.lastOrNull { it.contains("DECISION:") } ?: lastMessages.lastOrNull().orEmpty()
    } else {
        lastMessages.lastOrNull().orEmpty()
    }
    return copy(
        jobStatus = status,
        running = status == JobStatus.RUNNING,
        lastMessageText = text,
    )
}

fun JsonObject.toClarifyQuestion(): ClarifyQuestion = ClarifyQuestion(
    qid = str("qid"),
    question = str("question"),
    choices = (this["choices"] as? JsonArray)?.mapNotNull {
        runCatching { it.toString().trim('"') }.getOrNull()
    } ?: emptyList(),
    multiSelect = bool("multi_select"),
)

// The gateway re-enters a session with role=user when a background process or a delegation
// finishes, so the agent wakes up and continues. Those turns are machinery, not the human.
private const val INTERNAL_FOOTER = "[INTERNAL NOTIFICATION —"

private const val INTERNAL_FOOTER_PROVENANCE = "[INTERNAL NOTIFICATION — generated by the Hermes gateway"

private const val INTERNAL_PREFIX_PROCESS = "[IMPORTANT: Background process"

private const val INTERNAL_PREFIX_ASYNC = "[ASYNC "

/** True when [text] is a gateway internal event rather than something a human wrote. */
private fun isInternalEvent(text: String): Boolean {
    val head = text.trimStart()
    return head.startsWith(INTERNAL_PREFIX_PROCESS) ||
        head.startsWith(INTERNAL_PREFIX_ASYNC) ||
        text.contains(INTERNAL_FOOTER_PROVENANCE)
}

/** The event text without the trailing machine footer; the trimmed text when nothing is left. */
private fun withoutInternalFooter(text: String): String {
    val cut = text.indexOf(INTERNAL_FOOTER)
    if (cut < 0) return text.trim()
    return text.substring(0, cut).trim().ifBlank { text.trim() }
}

fun JsonObject.toChatMessage(): ChatMessage? {
    if (strOrNull("display_kind") == "hidden") return null
    val role = when (str("role")) {
        "user" -> MessageRole.USER
        "assistant" -> MessageRole.ASSISTANT
        "tool" -> MessageRole.TOOL
        else -> MessageRole.SYSTEM
    }
    val rawText = str("text")
    // A process/delegation completion re-enters as a user turn; show it as an internal event, not
    // as the user's own message, and keep only the part a human can read.
    val internal = role == MessageRole.USER && isInternalEvent(rawText)
    val text = if (internal) withoutInternalFooter(rawText) else rawText
    val reasoning = strOrNull("reasoning") ?: strOrNull("reasoning_content") ?: ""
    val rawTimestamp = double("timestamp")
    val timestamp = if (rawTimestamp > 0) (rawTimestamp * 1000.0).toLong() else System.currentTimeMillis()
    val rowId = this["row_id"]?.let {
        runCatching { it.jsonPrimitive.longOrNull }.getOrNull()
    }
    if (role == MessageRole.TOOL) {
        val content = this["content"]?.toString()?.takeIf { it != "null" && it.isNotBlank() }
        return ChatMessage(
            role = MessageRole.TOOL,
            toolName = strOrNull("name"),
            toolContext = strOrNull("context"),
            toolResult = content,
            toolDone = true,
            timestamp = timestamp,
            rowId = rowId,
        )
    }
    if (role == MessageRole.SYSTEM && text.isBlank()) return null
    if (text.isBlank() && reasoning.isBlank()) return null
    return ChatMessage(
        role = role,
        text = text,
        reasoning = reasoning,
        timestamp = timestamp,
        rowId = rowId,
        internal = internal,
    )
}

/** A string field that can never throw: the REST transcript mixes scalar and object payloads. */
private fun JsonObject.safeStr(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

/**
 * The text of a stored `content` payload: a plain string, or the text parts of a content list
 * (`{"type":"text","text":…}`; an image part reads `[image]`). A tool result stored as an object
 * keeps its JSON rather than rendering as an empty row.
 */
private fun contentText(content: JsonElement?): String = when (content) {
    is JsonPrimitive -> content.contentOrNull.orEmpty()
    is JsonArray -> content.mapNotNull { part ->
        when (part) {
            is JsonPrimitive -> part.contentOrNull
            is JsonObject -> if (part.safeStr("type") == "image_url") "[image]" else part.safeStr("text")
            else -> null
        }
    }.filter { it.isNotBlank() }.joinToString("\n")
    is JsonObject -> content.toString()
    else -> ""
}

/**
 * A message of the stored transcript, read over REST (`GET /api/sessions/{id}/messages`).
 *
 * The REST projection ships the payload under `content` (a string or a list of content parts) where
 * `session.resume` ships `text`, and `display_content` is its display-only projection (a compaction
 * summary, a steered turn's own words) — that one wins over both, exactly as the dashboard renders
 * it. [ChatMessage.id] is derived from the stored row id, so a page fetched twice can be merged
 * without a duplicate list key, and [ChatMessage.rowId] carries the raw id for [mergeHistory].
 */
fun JsonObject.toHistoryMessage(): ChatMessage? {
    if (safeStr("display_kind") == "hidden") return null
    val role = when (safeStr("role")) {
        "user" -> MessageRole.USER
        "assistant" -> MessageRole.ASSISTANT
        "tool" -> MessageRole.TOOL
        else -> MessageRole.SYSTEM
    }
    val rowId = this["id"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
        ?: this["row_id"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
    val rawText = safeStr("display_content")
        ?: safeStr("text")
        ?: contentText(this["content"])
    val stamp = double("timestamp")
    val timestamp = if (stamp > 0) (stamp * 1000.0).toLong() else System.currentTimeMillis()
    val id = if (rowId != null) "stored-$rowId" else UUID.randomUUID().toString()
    if (role == MessageRole.TOOL) {
        return ChatMessage(
            id = id,
            role = MessageRole.TOOL,
            toolName = safeStr("tool_name"),
            toolResult = rawText.takeIf { it.isNotBlank() },
            toolDone = true,
            timestamp = timestamp,
            rowId = rowId,
        )
    }
    // The stored transcript carries the same gateway-internal turns the live stream does.
    val internal = role == MessageRole.USER && isInternalEvent(rawText)
    val text = if (internal) withoutInternalFooter(rawText) else rawText
    val reasoning = safeStr("reasoning") ?: safeStr("reasoning_content") ?: ""
    if (role == MessageRole.SYSTEM && text.isBlank()) return null
    if (text.isBlank() && reasoning.isBlank()) return null
    return ChatMessage(
        id = id,
        role = role,
        text = text,
        reasoning = reasoning,
        timestamp = timestamp,
        rowId = rowId,
        internal = internal,
    )
}

/** How far apart a streamed message and its stored row can be stamped by the round-trip. */
private const val STREAM_TWIN_WINDOW_MS = 120_000L

/**
 * [page] merged into [existing] without duplicates, oldest message first.
 *
 * A page is fetched while a turn may be streaming, and a pull-to-refresh asks for the same rows
 * again: a message whose stored row is already on screen is dropped, and so is one whose role and
 * text match a message the live stream added (its twin has no row id yet). Ordering by stamp keeps
 * the transcript chronological when an older page lands above newer live messages.
 */
fun mergeHistory(existing: List<ChatMessage>, page: List<ChatMessage>): List<ChatMessage> {
    if (page.isEmpty()) return existing
    if (existing.isEmpty()) return page
    val rowIds = existing.mapNotNullTo(HashSet()) { it.rowId }
    val streamed = existing.filter { it.rowId == null }
    val merged = existing.toMutableList()
    for (message in page) {
        val rowId = message.rowId
        if (rowId != null) {
            if (!rowIds.add(rowId)) continue
        }
        val twin = streamed.firstOrNull {
            it.role == message.role &&
                it.text.trim() == message.text.trim() &&
                abs(it.timestamp - message.timestamp) <= STREAM_TWIN_WINDOW_MS
        }
        if (twin != null) continue
        merged += message
    }
    return merged.sortedWith(compareBy({ it.timestamp }, { it.rowId ?: Long.MAX_VALUE }))
}

