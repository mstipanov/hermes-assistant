package hr.sting.hermes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hr.sting.hermes.R
import hr.sting.hermes.data.HermesUiState
import hr.sting.hermes.data.ThreadState

/**
 * A job thread in its own full-screen view, drawn over the home conversation.
 *
 * The thread's transcript comes from [ThreadState] and the composer writes the thread's own draft,
 * so the home chat — its messages, its draft and the orb — is exactly where the user left it. Back
 * returns to it without a round-trip ([hr.sting.hermes.HermesController.closeThread]).
 *
 * The view is text-only on purpose: the orb and the voice loop belong to the home conversation, and
 * a job thread's reply must never be spoken or drawn there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadChatScreen(
    state: HermesUiState,
    thread: ThreadState,
    onBack: () -> Unit,
    onConnect: () -> Unit,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onApprove: (String) -> Unit,
    onConfirmDeviceAction: (Boolean) -> Unit,
    onClarify: (Map<String, String?>) -> Unit,
    onDismissRequest: () -> Unit,
    onClearMessage: () -> Unit,
    onRemoveQueued: (Int) -> Unit = {},
    onFileRetry: (String) -> Unit = {},
    onLoadOlder: () -> Unit = {},
    onRefreshHistory: () -> Unit = {},
) {
    // The system back button leaves the thread, never the app.
    BackHandler(onBack = onBack)
    val snackbar = remember { SnackbarHostState() }
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(state.notice) {
        val message = state.notice
        if (!message.isNullOrBlank()) {
            snackbar.showSnackbar(message)
            onClearMessage()
        }
    }
    LaunchedEffect(thread.storedId) {
        keyboard?.hide()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            // "⚙ Tetris · razvoj": the session title is the thread's own name.
                            text = thread.title.ifBlank {
                                stringResource(R.string.thread_fallback_title)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (thread.running) {
                                stringResource(R.string.job_running)
                            } else {
                                stringResource(R.string.job_done)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    if (thread.running) {
                        IconButton(onClick = onStop) {
                            Icon(
                                Icons.Filled.Stop,
                                contentDescription = stringResource(R.string.stop),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // Same inset handling as the home chat: consume the scaffold's navigation-bar
                // padding before the IME padding, or the composer floats a navbar above the keyboard.
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            if (!state.connected) {
                ConnectionBanner(state.link, onConnect)
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    thread.messages.isEmpty() && thread.loading -> ThreadPlaceholder(
                        text = stringResource(R.string.thread_loading),
                        busy = true,
                    )
                    // The stored transcript exists but could not be read: say so and offer the one
                    // gesture that tries again, instead of claiming the thread is empty.
                    thread.messages.isEmpty() && thread.historyFailed -> ThreadPlaceholder(
                        text = stringResource(R.string.history_load_failed),
                        busy = false,
                        onRetry = onRefreshHistory,
                    )
                    thread.messages.isEmpty() -> ThreadPlaceholder(
                        text = stringResource(R.string.thread_empty),
                        busy = false,
                    )
                    else -> MessageList(
                        messages = thread.messages,
                        onFileRetry = onFileRetry,
                        conversationKey = thread.storedId,
                        hasMore = thread.hasMore,
                        loadingOlder = thread.loadingOlder,
                        historyFailed = thread.historyFailed,
                        refreshing = thread.refreshing,
                        onLoadOlder = onLoadOlder,
                        onRefresh = onRefreshHistory,
                    )
                }
            }

            state.error?.let { error ->
                ErrorBanner(error = error, onDismiss = onClearMessage)
            }

            state.approval?.let { prompt ->
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    ApprovalCard(prompt = prompt, onChoice = onApprove)
                }
            }

            state.deviceConfirm?.let { prompt ->
                Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    DeviceActionCard(
                        prompt = prompt,
                        onAllow = { onConfirmDeviceAction(true) },
                        onDeny = { onConfirmDeviceAction(false) },
                    )
                }
            }

            val firstQueued = state.queued.firstOrNull()
            if (firstQueued != null) {
                QueuedRow(
                    count = state.queued.size,
                    preview = firstQueued.text.ifBlank {
                        firstQueued.attachments.joinToString(", ") { it.name }
                    },
                    onDrop = { onRemoveQueued(0) },
                )
            }

            InputBar(
                value = thread.draft,
                running = thread.running,
                hasAttachments = false,
                onInput = onInput,
                onSend = onSend,
                onStop = onStop,
                onMic = {},
                onCamera = {},
                onGallery = {},
                onFile = {},
                focusRequester = inputFocus,
                minimal = true,
            )
        }

        state.clarify?.let { prompt ->
            ClarifyDialog(
                prompt = prompt,
                onSubmit = onClarify,
                onDismiss = onDismissRequest,
            )
        }
    }
}

@Composable
private fun ThreadPlaceholder(
    text: String,
    busy: Boolean,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (onRetry != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = if (busy) 14.dp else 0.dp),
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.retry))
            }
        }
    }
}
