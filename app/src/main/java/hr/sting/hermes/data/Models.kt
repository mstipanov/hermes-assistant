package hr.sting.hermes.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.UUID

enum class MessageRole { USER, ASSISTANT, TOOL, SYSTEM, FILE }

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

/** A session title split into its job and thread halves. */
data class JobThreadTitle(val job: String, val thread: String?) {
    /** "Tetris · razvoj" — the title without the marker. */
    val display: String get() = if (thread.isNullOrBlank()) job else job + JOB_SEPARATOR + thread
}

/** "⚙ Tetris · razvoj" → job "Tetris", thread "razvoj"; null for an ordinary conversation. */
fun parseJobThreadTitle(title: String): JobThreadTitle? {
    val trimmed = title.trim()
    if (!trimmed.startsWith(JOB_MARKER)) return null
    val rest = trimmed.removePrefix(JOB_MARKER).trim()
    if (rest.isEmpty()) return null
    // Split on the FIRST separator: a thread name may itself contain " · ".
    val split = rest.indexOf(JOB_SEPARATOR)
    val job = (if (split < 0) rest else rest.substring(0, split)).trim()
    if (job.isEmpty()) return null
    val thread = if (split < 0) null else rest.substring(split + JOB_SEPARATOR.length).trim()
    return JobThreadTitle(job = job, thread = thread?.takeIf { it.isNotEmpty() })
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
     * A job session the app shows as working: its row is open AND it saw activity within
     * [ACTIVE_WINDOW_SECONDS]. Decided once, in [toSessionRow], because the job poll only
     * republishes a list whose rows differ — a clock read inside a getter would leave a job that
     * went quiet painted "running" for as long as nothing else about the list changed.
     */
    val running: Boolean = false,
) {
    /** A job thread (by title marker) or a headless run, not a conversation the user started. */
    val isJob: Boolean get() = jobName != null || source.lowercase() in JOB_SOURCES

    /** The job parked on a question (its last message carries the DECISION: line). */
    val needsDecision: Boolean get() = isJob && preview.contains("DECISION:")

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
    return copy(title = title, jobName = parsed?.job, threadName = parsed?.thread)
}

/** What a job as a whole is doing, loudest thread first: a parked thread outranks a busy one. */
enum class JobState { RUNNING, NEEDS_DECISION, IDLE }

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

    /** The one word the drawer shows for the job. */
    val state: JobState get() = when {
        needsDecision -> JobState.NEEDS_DECISION
        running -> JobState.RUNNING
        else -> JobState.IDLE
    }

    /** The thread that summarises the job: the most recently started one. */
    val newest: SessionRow? get() = threads.maxByOrNull { it.startedAt }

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

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val changelog: List<String> = emptyList(),
    val sha256: String? = null,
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
    /** True while the lazy resume is in flight. */
    val loading: Boolean = false,
)

data class UpdateUiState(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progress: Float? = null,
    val upToDate: Boolean = false,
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
    val currentRuntimeId: String? = null,
    val currentStoredId: String? = null,
    val title: String = "",
    val model: String = "",
    /** The home conversation: the main chat and the orb render this and never a thread's transcript. */
    val homeMessages: List<ChatMessage> = emptyList(),
    /** The home chat's composer text; a thread has its own draft in [ThreadState.draft]. */
    val input: String = "",
    val running: Boolean = false,
    /** The job thread opened on top of the home conversation; null on the normal chat. */
    val thread: ThreadState? = null,
    val approval: ApprovalPrompt? = null,
    val clarify: ClarifyPrompt? = null,
    val deviceConfirm: DeviceActionPrompt? = null,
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
) {
    val connected: Boolean get() = link is LinkState.Ready

    /** The transcript of the conversation on screen: the open thread's, or the home conversation's. */
    val visibleMessages: List<ChatMessage> get() = thread?.messages ?: homeMessages

    /** The draft of the conversation on screen: a thread has its own, the home chat keeps [input]. */
    val visibleDraft: String get() = thread?.draft ?: input

    /** True while the conversation on screen — home or the open thread — has a turn running. */
    val visibleRunning: Boolean get() = thread?.running ?: running
}

/** [nowSeconds] is the clock the [SessionRow.running] decision is taken with — one read per list refresh. */
fun JsonObject.toSessionRow(nowSeconds: Double = System.currentTimeMillis() / 1000.0): SessionRow {
    val title = str("title").ifBlank { "Bez naslova" }
    // "⚙ Tetris · razvoj" is a job thread; any other title is an ordinary conversation.
    val parsed = parseJobThreadTitle(title)
    val source = str("source")
    val endedAt = strOrNull("ended_at")?.toDoubleOrNull()
    // A oneshot/CLI run leaves ended_at NULL forever; the last activity is what says a job is done.
    val lastActivityAt = double("last_activity_at").takeIf { it > 0.0 }
    val isJob = parsed?.job != null || source.lowercase() in SessionRow.JOB_SOURCES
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
        running = isJob && endedAt == null && SessionRow.isActive(lastActivityAt, nowSeconds),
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

