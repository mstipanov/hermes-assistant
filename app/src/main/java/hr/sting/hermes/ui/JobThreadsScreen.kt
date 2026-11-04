package hr.sting.hermes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import hr.sting.hermes.R
import hr.sting.hermes.data.ENGINE_OPENCODE
import hr.sting.hermes.data.JOB_MARKER
import hr.sting.hermes.data.JobGroup
import hr.sting.hermes.data.JobState
import hr.sting.hermes.data.JobStatus
import hr.sting.hermes.data.SessionRow

/**
 * The engine that executed a job thread, as a small muted chip: „opencode" when the `hermes-job`
 * wrapper ran that thread through the OpenCode CLI. It sits beside the row, never inside the
 * title text, so the thread's name stays exactly what the wrapper and the app both write.
 */
@Composable
private fun EngineChip(engine: String) {
    val label = when (engine) {
        ENGINE_OPENCODE -> stringResource(R.string.job_engine_opencode)
        else -> engine
    }
    Text(
        label,
        maxLines = 1,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * „OpenCode ↗" — the way into an OpenCode thread's console, beside its engine mark.
 *
 * Tapping it opens the console when the thread's link is already known and otherwise opens the
 * thread, which hydrates the transcript the link lives in; it never falls back to the bare host.
 * Same line height and padding as [EngineChip], so a row that carries it is exactly as tall as one
 * that does not.
 */
@Composable
private fun OpenCodeChip(onClick: () -> Unit) {
    Text(
        stringResource(R.string.job_opencode_open),
        maxLines = 1,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            // A finger, not a mouse: the visible chip stays small, but the touch target takes the
            // whole 48dp the platform asks for, so the row height does not change.
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * One row per job in the drawer: the ⚙ marker plus the job name, its state, how many threads it
 * has, and the newest thread's preview. Tapping it opens [JobThreadsScreen].
 */
@Composable
fun JobGroupItem(
    job: JobGroup,
    current: Boolean,
    onClick: () -> Unit,
    onOpenCode: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val newest = job.newest
    Surface(
        color = if (current) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            Color.Transparent
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    JOB_MARKER + job.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    // The chip keeps its width; a long job name ellipsises instead of pushing it out.
                    modifier = Modifier.weight(1f, fill = false),
                )
                // The engine that ran the thread this row previews, kept out of the title text.
                val engine = job.engine
                if (engine != null && newest != null) {
                    Spacer(Modifier.width(6.dp))
                    // One chip, not two: „OpenCode ↗" already names the engine and is the way in,
                    // so the plain engine label would just repeat it.
                    if (engine == ENGINE_OPENCODE) {
                        OpenCodeChip { onOpenCode(newest.id) }
                    } else {
                        EngineChip(engine)
                    }
                }
            }
            if (newest != null && newest.preview.isNotBlank()) {
                Text(
                    newest.preview,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job.needsDecision) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            val threads = pluralStringResource(
                R.plurals.job_thread_count,
                job.threads.size,
                job.threads.size,
            )
            val meta = listOf(relativeTime(context, job.lastActivity.toLong()), jobStatus(job), threads)
                .filter { it.isNotBlank() }
            Text(
                meta.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The job's state in one word: a thread waiting for an answer outranks a busy one. */
@Composable
private fun jobStatus(job: JobGroup): String = when (job.state) {
    JobState.NEEDS_DECISION -> stringResource(R.string.job_decision)
    JobState.RUNNING -> stringResource(R.string.job_running)
    JobState.FAILED -> stringResource(R.string.job_failed)
    JobState.IDLE -> stringResource(R.string.job_done)
}

/** The same one-word state for a single session. */
@Composable
private fun threadStatus(thread: SessionRow): String = when {
    thread.needsDecision -> stringResource(R.string.job_decision)
    thread.running -> stringResource(R.string.job_running)
    thread.jobStatus == JobStatus.FAILED -> stringResource(R.string.job_failed)
    else -> stringResource(R.string.job_done)
}

/**
 * The threads of one job, full screen: the job's name on top, a "New session" button, and one
 * row per thread. Picking a thread hands its session id to the caller and closes the screen.
 */
@Composable
fun JobThreadsScreen(
    job: JobGroup,
    currentStoredId: String?,
    /** Hoisted by the chat so a thread round-trip returns to the same scroll position. */
    listState: LazyListState = rememberLazyListState(),
    onSelectThread: (String) -> Unit,
    onCreateThread: (String, String) -> Unit,
    onDismiss: () -> Unit,
    openCodeLinks: Map<String, String> = emptyMap(),
) {
    var naming by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // The console link lives in the thread's transcript, so a thread that was never opened has no
    // entry yet: its chip opens the thread (which hydrates it) instead of a dead link.
    val openCode: (String) -> Unit = { id ->
        val url = openCodeLinks[id]
        if (url != null) openExternalUrl(context, url) else onSelectThread(id)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                    Text(
                        JOB_MARKER + job.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = { naming = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.new_session))
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    items(job.threads, key = { it.id }) { thread ->
                        ThreadRow(
                            thread = thread,
                            current = thread.id == currentStoredId,
                            onClick = { onSelectThread(thread.id) },
                            onOpenCode = openCode,
                        )
                    }
                }
            }
        }
    }
    if (naming) {
        NewThreadDialog(
            jobName = job.name,
            onDismiss = { naming = false },
            onCreate = { name ->
                naming = false
                onCreateThread(job.name, name)
            },
        )
    }
}

@Composable
internal fun ThreadRow(
    thread: SessionRow,
    current: Boolean,
    onClick: () -> Unit,
    onOpenCode: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val dot = when {
        thread.needsDecision -> MaterialTheme.colorScheme.error
        thread.running -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        color = if (current) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            Color.Transparent
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dot, CircleShape),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        thread.threadName?.takeIf { it.isNotBlank() } ?: thread.displayTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // Only threads the wrapper handed to another engine carry this; a plain
                    // Hermes thread renders exactly as before.
                    thread.engine?.let { engine ->
                        Spacer(Modifier.width(6.dp))
                        if (engine == ENGINE_OPENCODE) {
                            OpenCodeChip { onOpenCode(thread.id) }
                        } else {
                            EngineChip(engine)
                        }
                    }
                }
                if (thread.preview.isNotBlank()) {
                    Text(
                        thread.preview,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (thread.needsDecision) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Text(
                    relativeTime(context, thread.startedAt.toLong()) + " · " + threadStatus(thread),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** Asks for a thread name; the job name is fixed, so only the second half is typed here. */
@Composable
private fun NewThreadDialog(
    jobName: String,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val trimmed = name.trim()
    Dialog(
        onDismissRequest = onDismiss,
        // The keyboard must not cover the Create button: draw behind the system bars and pad by
        // the IME inset, the documented pairing for a dialog with a text field.
        properties = DialogProperties(decorFitsSystemWindows = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .imePadding()
                    .padding(18.dp),
            ) {
                Text(
                    stringResource(R.string.job_thread_new_title, jobName),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.job_thread_name_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { onCreate(trimmed) }, enabled = trimmed.isNotEmpty()) {
                        Text(stringResource(R.string.create))
                    }
                }
            }
        }
    }
}
