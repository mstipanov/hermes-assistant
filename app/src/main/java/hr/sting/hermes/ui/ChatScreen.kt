package hr.sting.hermes.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import hr.sting.hermes.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import hr.sting.hermes.data.ChatMessage
import hr.sting.hermes.data.HermesUiState
import hr.sting.hermes.data.LinkState
import hr.sting.hermes.data.MessageRole
import hr.sting.hermes.data.PendingAttachment
import hr.sting.hermes.data.SessionRow
import hr.sting.hermes.data.ThreadReturn
import hr.sting.hermes.util.AssistantSettings
import hr.sting.hermes.voice.VoiceDiagnostics
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: HermesUiState,
    onConnect: () -> Unit,
    onNewChat: () -> Unit,
    onSelectSession: (String, Boolean) -> Unit,
    onRenameSession: (String, String) -> Unit,
    onOpenThread: (String, ThreadReturn) -> Unit,
    onOpenJob: (String, Boolean) -> Unit,
    onCloseJob: () -> Unit,
    onOpenDrawer: () -> Unit,
    onCloseDrawer: () -> Unit,
    onCreateJobThread: (String, String) -> Unit,
    onOpenSettings: () -> Unit,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    onFinishVoice: () -> Unit,
    onApprove: (String) -> Unit,
    onConfirmDeviceAction: (Boolean) -> Unit,
    onClarify: (Map<String, String?>) -> Unit,
    onDismissRequest: () -> Unit,
    onClearMessage: () -> Unit,
    onEnableWakeWord: () -> Unit,
    onStartVoiceService: () -> Unit,
    onBackToVoice: (() -> Unit)? = null,
    onAddAttachment: (PendingAttachment) -> Unit = {},
    onRemoveAttachment: (String) -> Unit = {},
    onRemoveQueued: (Int) -> Unit = {},
    onFileRetry: (String) -> Unit = {},
    onLoadOlder: () -> Unit = {},
    onRefreshHistory: () -> Unit = {},
) {
    BackHandler(enabled = onBackToVoice != null && !state.drawerOpen) { onBackToVoice?.invoke() }
    // The drawer's visibility lives in the controller ([HermesUiState.drawerOpen]) so a thread
    // picked in it can put the same drawer back on screen: this composable is replaced while a
    // thread is open, and the drawer content's scroll and section toggles are restored with it.
    //
    // Deliberately not rememberSaveable: the saved DrawerValue can be the one from before the
    // drawer started closing, while the controller state is what the user must see. The initial
    // value therefore comes from the state and the controller drives every later change.
    val drawerState = remember {
        DrawerState(
            initialValue = if (state.drawerOpen) DrawerValue.Open else DrawerValue.Closed,
            confirmStateChange = { true },
        )
    }
    // State -> drawer (the hamburger, and a list revealed after a thread closes).
    LaunchedEffect(state.drawerOpen) {
        if (state.drawerOpen) drawerState.open() else drawerState.close()
    }
    // Drawer -> state (the scrim, a swipe, or the system back). One press closes it once.
    LaunchedEffect(drawerState.currentValue) {
        when (drawerState.currentValue) {
            DrawerValue.Open -> if (!state.drawerOpen) onOpenDrawer()
            DrawerValue.Closed -> if (state.drawerOpen) onCloseDrawer()
        }
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val galleryFilename = stringResource(R.string.gallery_filename)
    val fileFallbackName = stringResource(R.string.file)
    val cameraFilename = stringResource(R.string.camera_filename)
    val attachmentNotLoaded = stringResource(R.string.attachment_not_loaded)
    var assistantRoleHeld by remember { mutableStateOf(AssistantSettings.isRoleHeld(context)) }
    var assistantBannerDismissed by rememberSaveable { mutableStateOf(false) }
    // The service banner is dismissible: after a few starts the user knows where it lives, and the
    // line must not keep eating the top of the conversation.
    var voiceBannerDismissed by rememberSaveable { mutableStateOf(false) }
    // Scroll position of the job thread list: it is remembered here, above the sheet, so opening
    // a thread and coming back lands on the same rows instead of the top.
    val jobListState = rememberLazyListState()
    val voiceDiag by VoiceDiagnostics.state.collectAsStateWithLifecycle()
    val inputFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var lastAttachmentCount by remember { mutableStateOf(0) }
    LaunchedEffect(state.pendingAttachments.size) {
        if (state.pendingAttachments.size > lastAttachmentCount) {
            inputFocus.requestFocus()
            keyboardController?.show()
        }
        lastAttachmentCount = state.pendingAttachments.size
    }
    val handsFreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) onEnableWakeWord() }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val ingest: (Uri, String) -> Unit = { uri, fallback ->
        scope.launch {
            runCatching { readAttachment(context, uri, fallback) }
                .onSuccess { attachment -> attachment?.let(onAddAttachment) }
                .onFailure {
                    snackbar.showSnackbar(
                        it.message ?: attachmentNotLoaded,
                    )
                }
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = cameraUri
        cameraUri = null
        if (success && uri != null) ingest(uri, cameraFilename)
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> uri?.let { ingest(it, galleryFilename) } }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { ingest(it, fileFallbackName) } }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                assistantRoleHeld = AssistantSettings.isRoleHeld(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) onMic() }
    val micAction = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            onMic()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(state.notice) {
        val message = state.notice
        if (!message.isNullOrBlank()) {
            snackbar.showSnackbar(message)
            onClearMessage()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
            ) {
                DrawerContent(
                    state = state,
                    onNewChat = {
                        onCloseDrawer()
                        onNewChat()
                    },
                    onSelectSession = { id ->
                        onCloseDrawer()
                        // Picked in the sessions drawer: back reopens this same drawer.
                        onSelectSession(id, true)
                    },
                    onRenameSession = onRenameSession,
                    onOpenJob = { key, _ ->
                        // Picked in the drawer: closing the job's thread list reveals it again.
                        onOpenJob(key, true)
                    },
                    onOpenThread = { id ->
                        onCloseDrawer()
                        // Picked in the sessions list: back reopens this same drawer.
                        onOpenThread(id, ThreadReturn.DRAWER)
                    },
                    onSettings = {
                        onCloseDrawer()
                        onOpenSettings()
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = state.title.ifBlank {
                                    stringResource(R.string.new_chat)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (state.model.isNotBlank()) {
                                Text(
                                    text = state.model,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(
                                Icons.Filled.Menu,
                                contentDescription = stringResource(R.string.sessions),
                            )
                        }
                    },
                    actions = {
                        onBackToVoice?.let { back ->
                            IconButton(onClick = back) {
                                Icon(
                                    Icons.Filled.GraphicEq,
                                    contentDescription = stringResource(R.string.voice_mode),
                                )
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.cd_settings),
                            )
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
                    // The scaffold already spends the navigation-bar height at the bottom. Without
                    // consuming it here the composer's IME padding would add a second block of dead
                    // space between itself and the keyboard.
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                if (!state.connected) {
                    ConnectionBanner(state.link, onConnect)
                }

                if (!assistantRoleHeld && !assistantBannerDismissed) {
                    AssistantBanner(
                        onOpenSettings = { AssistantSettings.openAssistantSettings(context) },
                        onDismiss = { assistantBannerDismissed = true },
                    )
                }

                // The two banners are exclusive, and both follow the wake-word switch: with it off
                // there is no service to be "not running" — that is the user's choice, not a fault,
                // so the fault line must never appear in its place.
                if (!state.settings.wakeWordEnabled) {
                    VoiceBanner(
                        text = stringResource(R.string.wake_word_off_title),
                        action = stringResource(R.string.enable),
                        onAction = {
                            if (ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                            ) {
                                onEnableWakeWord()
                            } else {
                                handsFreeLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                    )
                } else if (!voiceDiag.serviceRunning && !voiceBannerDismissed) {
                    // Nothing at all while the service runs: the line only exists to fix it.
                    VoiceBanner(
                        text = stringResource(R.string.voice_service_inactive_title),
                        action = stringResource(R.string.start),
                        onAction = onStartVoiceService,
                        onDismiss = { voiceBannerDismissed = true },
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    // The main chat renders the HOME conversation only: a job thread has its own
                    // screen (ThreadChatScreen) and never appears here. A lazily resumed home
                    // conversation starts with its newest REST page and reads back as the user
                    // scrolls up, so an empty list here is a conversation that really has none.
                    if (state.homeMessages.isEmpty()) {
                        EmptyState(onSuggestion = { text ->
                            onInput(text)
                            onSend()
                        })
                    } else {
                        MessageList(
                            messages = state.homeMessages,
                            onFileRetry = onFileRetry,
                            conversationKey = state.currentStoredId.orEmpty(),
                            hasMore = state.homeHasMore,
                            loadingOlder = state.homeLoadingOlder,
                            historyFailed = state.homeHistoryFailed,
                            refreshing = state.homeRefreshing,
                            onLoadOlder = onLoadOlder,
                            onRefresh = onRefreshHistory,
                        )
                    }
                }

                if (state.pendingAttachments.isNotEmpty()) {
                    AttachmentStrip(
                        attachments = state.pendingAttachments,
                        onRemove = onRemoveAttachment,
                    )
                }

                VoicePanel(
                    voiceState = state.voiceState,
                    manual = state.manualCapture,
                    onCancel = onStop,
                    onFinish = onFinishVoice,
                )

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
                    value = state.input,
                    running = state.running,
                    hasAttachments = state.pendingAttachments.isNotEmpty(),
                    onInput = onInput,
                    onSend = onSend,
                    onStop = onStop,
                    onMic = {
                        when {
                            state.voiceState == "idle" -> micAction()
                            state.manualCapture -> onFinishVoice()
                            else -> onStop()
                        }
                    },
                    focusRequester = inputFocus,
                    onCamera = {
                        val uri = cameraOutputUri(context)
                        cameraUri = uri
                        cameraLauncher.launch(uri)
                    },
                    onGallery = { galleryLauncher.launch("image/*") },
                    onFile = { fileLauncher.launch(arrayOf("*/*")) },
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

    // Back while the sessions drawer is on screen closes it and nothing else. The drawer's own
    // predictive-back callback sits below the activity handlers, so without this one press would
    // also run the chat's "back to voice" action and leave the drawer marked open behind it.
    BackHandler(enabled = state.drawerOpen) { onCloseDrawer() }

    // The job screen sits above the chat: picking a thread opens it in its own view (the home
    // conversation stays untouched behind it), and a new thread is created as the home session.
    // The list itself stays in the controller state, so the thread's back returns to the same job.
    val openJobGroup = state.openJob?.let { key -> state.jobs.firstOrNull { it.key == key } }
    if (openJobGroup != null) {
        JobThreadsScreen(
            job = openJobGroup,
            currentStoredId = state.currentStoredId,
            listState = jobListState,
            onSelectThread = { id -> onOpenThread(id, ThreadReturn.SHEET) },
            onCreateThread = { jobName, threadName ->
                onCloseJob()
                onCreateJobThread(jobName, threadName)
            },
            onDismiss = onCloseJob,
            openCodeLinks = state.opencodeLinks,
        )
    }
}

/**
 * The transcript of the conversation on screen.
 *
 * [hasMore] / [historyFailed] describe the stored part of the transcript: a lazily resumed
 * conversation shows its newest page and fetches the rest over REST as the user reads up, so the
 * list carries one quiet row above the messages — "load older", or the honest line when the stored
 * history could not be read. [conversationKey] is the session the messages belong to: a prepended
 * page changes the first message, so "this is a different conversation" cannot be read off the
 * transcript itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageList(
    messages: List<ChatMessage>,
    onFileRetry: (String) -> Unit,
    conversationKey: String = "",
    hasMore: Boolean = false,
    loadingOlder: Boolean = false,
    historyFailed: Boolean = false,
    refreshing: Boolean = false,
    onLoadOlder: () -> Unit = {},
    onRefresh: () -> Unit = {},
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Pinned means the newest message is on screen: only then does growing content follow the
    // bottom. Scrolling up to read history un-pins the list and suspends auto-scrolling.
    val pinned by remember(listState) {
        derivedStateOf { !listState.canScrollForward }
    }
    // What arrived while the user was reading history: counted instead of yanked into view.
    var unread by remember { mutableStateOf(0) }
    // The newest message already accounted for, and in which conversation. The conversation is
    // null until the first pass, which is what lands an opened conversation on its newest message.
    var accountedKey by remember { mutableStateOf<String?>(null) }
    var accountedSession by remember { mutableStateOf<String?>(null) }
    val lastLength = messages.lastOrNull()?.text?.length ?: 0
    val sessionKey = conversationKey
    // One row above the transcript: the page above it to load, or the honest line when the stored
    // history could not be read. It stays in the list while a page is loading and after a failure —
    // it is the affordance, not a load trigger that flashes past — so it must never be removed
    // mid-request. It is part of the list, so index maths accounts for it.
    val showHistoryRow = hasMore || loadingOlder || historyFailed
    val headerItems = if (showHistoryRow) 1 else 0
    // The message the viewport rested on when an older page was asked for. Once the page lands the
    // list is scrolled back onto it: reading history never jumps to the top.
    var anchorId by remember { mutableStateOf<String?>(null) }
    var anchorOffset by remember { mutableStateOf(0) }
    var anchorSize by remember { mutableStateOf(0) }
    // True when the row itself was the thing being looked at: the viewport is then pinned to the row
    // instead of to a message, so "Učitaj starije" stays put and the older page slides in under it.
    var anchorRow by remember { mutableStateOf(false) }
    // The row is the first item of the list, so it being on screen means the viewport is at the top
    // of what is loaded — "within about one viewport of the top" in practice. Triggering there,
    // while the row is visible, is what keeps it usable: prefetching a fixed number of items earlier
    // only pushes the row one page further away on every load, so it is a row the user can never
    // reach, and it flashes past exactly like before.
    val atLoadedTop by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index == 0
        }
    }
    val requestOlder: () -> Unit = {
        if (hasMore && !loadingOlder) {
            // The row is item 0 of the list, the messages follow it: an index off the lazy list has
            // to drop that one row before it addresses a message.
            anchorRow = headerItems == 1 && listState.firstVisibleItemIndex == 0
            anchorId = messages.getOrNull(listState.firstVisibleItemIndex - headerItems)?.id
            anchorOffset = listState.firstVisibleItemScrollOffset
            anchorSize = messages.size
            onLoadOlder()
        }
    }
    LaunchedEffect(sessionKey, messages.size, messages.lastOrNull()?.id) {
        if (accountedSession != sessionKey) {
            // A different conversation starts at its newest message with a clean badge.
            accountedSession = sessionKey
            accountedKey = messages.lastOrNull()?.id
            unread = 0
            if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
            return@LaunchedEffect
        }
        val last = messages.lastOrNull()?.id
        val known = accountedKey
        if (last == null || last == known) {
            accountedKey = last
            return@LaunchedEffect
        }
        // Only what was appended after the accounted message counts; a page prepended above the
        // viewport leaves the tail where it was and must not read as an arrival.
        val knownIndex = if (known == null) -1 else messages.indexOfFirst { it.id == known }
        accountedKey = last
        if (knownIndex < 0) return@LaunchedEffect
        val added = messages.subList(knownIndex + 1, messages.size)
        if (added.isEmpty()) return@LaunchedEffect
        if (pinned) {
            listState.scrollToItem(messages.lastIndex)
        } else {
            // Only what Hermes sent counts: the user's own message is never "unread" for them,
            // and a gateway-internal event is a quiet row rather than a new reply.
            unread += added.count { it.role != MessageRole.USER && !it.internal }
        }
    }
    // Streaming updates follow the bottom instantly, but never yank a user who scrolled up.
    LaunchedEffect(lastLength) {
        if (pinned && messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }
    // Back at the bottom, by the user's own scroll or by the button: the badge is spent.
    LaunchedEffect(pinned) {
        if (pinned) unread = 0
    }
    // The page above the anchor landed: put the viewport back on what was being read. When that was
    // the row itself the row is pinned instead, so the affordance stays put and the older page
    // appears under it.
    LaunchedEffect(messages.size, loadingOlder, anchorId, anchorRow) {
        if (anchorId == null && !anchorRow) return@LaunchedEffect
        if (messages.size != anchorSize) {
            if (anchorRow && headerItems == 1) {
                listState.scrollToItem(0, anchorOffset)
            } else {
                val index = messages.indexOfFirst { it.id == anchorId }
                if (index >= 0) listState.scrollToItem(index + headerItems, anchorOffset)
            }
            anchorId = null
            anchorRow = false
        } else if (!loadingOlder) {
            // The page added nothing the chat can render; drop the anchor so a later turn cannot
            // drag the viewport back to where it was.
            anchorId = null
            anchorRow = false
        }
    }
    // One auto-load per scroll gesture: resting on the row must not chain-load the whole transcript,
    // while a fresh scroll up to the row arms exactly one page. The row itself stays the manual way
    // through once that gesture's page is in — it is the affordance, not the trigger.
    var autoLoadArmed by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, atLoadedTop, hasMore, loadingOlder, historyFailed) {
        if (listState.isScrollInProgress) {
            autoLoadArmed = true
            return@LaunchedEffect
        }
        if (autoLoadArmed && atLoadedTop && hasMore && !loadingOlder && !historyFailed) {
            autoLoadArmed = false
            requestOlder()
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Bottom padding stays small: the composer already carries its own margin, and every
                // pixel here is dead space between the last message and the input row.
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (headerItems == 1) {
                    item(key = "history-header") {
                        HistoryHeaderRow(
                            failed = historyFailed,
                            loading = loadingOlder,
                            onLoad = requestOlder,
                        )
                    }
                }
                items(messages, key = { it.id }) { message ->
                    MessageBubble(message, onFileRetry)
                }
            }
        }
        if (unread > 0 && !pinned) {
            JumpToLatestButton(
                unread = unread,
                onClick = {
                    unread = 0
                    scope.launch { listState.scrollToItem(messages.lastIndex + headerItems) }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 8.dp),
            )
        }
    }
}

/**
 * The row above the loaded transcript: "load older" while the stored history has more, or the
 * honest line when the REST page did not load — tapping it (or pulling the list down) asks again.
 */
@Composable
private fun HistoryHeaderRow(failed: Boolean, loading: Boolean, onLoad: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp)
            Spacer(Modifier.width(8.dp))
        }
        TextButton(onClick = onLoad, enabled = !loading) {
            Text(
                text = stringResource(
                    when {
                        loading -> R.string.loading_older
                        failed -> R.string.history_load_failed
                        else -> R.string.load_older
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (failed && !loading) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Telegram-style "back to the newest message": a round button with a down arrow and the number of
 * messages that arrived while the user was reading history.
 */
@Composable
private fun JumpToLatestButton(unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.cd_jump_to_latest, unread)
    Box(
        modifier = modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(22.dp),
        )
        // The count rides on the button's top-right corner, half outside the round body.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 4.dp, y = (-4).dp)
                .sizeIn(minWidth = 18.dp, minHeight = 18.dp)
                .background(MaterialTheme.colorScheme.error, CircleShape)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (unread > 99) "99+" else unread.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onError,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EmptyState(onSuggestion: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .background(
                    brush = Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            Color.Transparent,
                        ),
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.empty_chat_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.empty_chat_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(22.dp))
        listOf(
            stringResource(R.string.suggestion_time),
            stringResource(R.string.suggestion_schedule),
            stringResource(R.string.suggestion_light),
        ).forEach { suggestion ->
            AssistChip(
                onClick = { onSuggestion(suggestion) },
                label = { Text(suggestion) },
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

/**
 * A single line above the chat: the voice state, its action and — when the service banner is
 * shown — an X that hides it for the app session. One row on purpose: a title, an explanation and
 * a tall gap used to take a third of the screen away from the conversation.
 */
@Composable
private fun VoiceBanner(
    text: String,
    action: String,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Mic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                // Never three lines: the sentence stays on one and ellipsizes on a narrow screen.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = action,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.voice_banner_dismiss),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantBanner(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.default_assistant_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.default_assistant_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.set_up)) }
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun ConnectionBanner(link: LinkState, onRetry: () -> Unit) {
    Surface(
        color = when (link) {
            is LinkState.Failed -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (link) {
                is LinkState.Failed -> {
                    Text(
                        text = link.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                is LinkState.Connecting -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.connecting_to_hermes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Text(
                        stringResource(R.string.not_connected_to_hermes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.connect)) }
                }
            }
        }
    }
}

@Composable
internal fun ErrorBanner(error: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun VoicePanel(
    voiceState: String,
    manual: Boolean,
    onCancel: () -> Unit,
    onFinish: () -> Unit,
) {
    if (voiceState == "idle") return
    val (label, active) = when (voiceState) {
        "listening" -> stringResource(
            if (manual) R.string.status_recording else R.string.status_listening,
        ) to true
        "transcribing" -> stringResource(R.string.status_transcribing) to true
        "thinking" -> stringResource(R.string.status_thinking) to true
        "speaking" -> stringResource(R.string.status_speaking) to false
        else -> return
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (manual && voiceState == "listening") {
                TextButton(onClick = onFinish) { Text(stringResource(R.string.send)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            } else {
                TextButton(onClick = onCancel) {
                    Text(
                        if (voiceState == "speaking") {
                            stringResource(R.string.interrupt)
                        } else {
                            stringResource(R.string.cancel)
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun QueuedRow(count: Int, preview: String, onDrop: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pluralStringResource(R.plurals.queued_waiting, count, count),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (preview.isNotBlank()) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDrop) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.queued_drop),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun InputBar(
    value: String,
    running: Boolean,
    hasAttachments: Boolean,
    focusRequester: FocusRequester,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onFile: () -> Unit,
    /** Text-only composer (a job thread): no attachment menu and no microphone. */
    minimal: Boolean = false,
) {
    var attachMenu by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        // No IME padding here: the screen owns it (together with the scaffold insets), otherwise
        // the composer sits a second keyboard-height above the keyboard.
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Row(
            // The row hugs its content: 40 dp controls and no vertical padding of its own, so the
            // whole composer is one compact line instead of a tall block of empty surface.
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!minimal) {
                Box {
                    IconButton(onClick = { attachMenu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.AttachFile,
                            contentDescription = stringResource(R.string.attachment),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.take_photo)) },
                            leadingIcon = { Icon(Icons.Filled.PhotoCamera, contentDescription = null) },
                            onClick = { attachMenu = false; onCamera() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.from_gallery)) },
                            leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                            onClick = { attachMenu = false; onGallery() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.file)) },
                            leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null) },
                            onClick = { attachMenu = false; onFile() },
                        )
                    }
                }
                IconButton(onClick = onMic, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.Mic,
                        contentDescription = stringResource(R.string.cd_voice),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            BasicTextField(
                value = value,
                onValueChange = onInput,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                decorationBox = { inner ->
                    Box {
                        if (value.isBlank()) {
                            Text(
                                if (hasAttachments) {
                                    stringResource(R.string.add_description)
                                } else {
                                    stringResource(R.string.message_hint)
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )
            if (running) {
                IconButton(onClick = onStop, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = stringResource(R.string.stop),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            // Typing is allowed while a turn runs: Send then queues the message instead of
            // losing it, so the button stays next to Stop.
            IconButton(
                onClick = onSend,
                modifier = Modifier.size(40.dp),
                enabled = value.isNotBlank() || hasAttachments,
            ) {
                Icon(
                    Icons.Filled.Send,
                    contentDescription = stringResource(R.string.send),
                    tint = if (value.isNotBlank() || hasAttachments) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun DrawerContent(
    state: HermesUiState,
    onNewChat: () -> Unit,
    onSelectSession: (String) -> Unit,
    onRenameSession: (String, String) -> Unit,
    onOpenJob: (String, Boolean) -> Unit,
    onOpenThread: (String) -> Unit,
    onSettings: () -> Unit,
) {
    // The sheet reads top to bottom: the conversation in use, the jobs that want the user, then
    // everything settled. Older conversations and finished jobs each fold behind their own "Više"
    // so the sheet opens short; the two toggles are independent.
    var showOlder by rememberSaveable { mutableStateOf(false) }
    var showFinished by rememberSaveable { mutableStateOf(false) }
    // The conversation the rename dialog is open for; null while it is closed.
    var renaming by remember { mutableStateOf<SessionRow?>(null) }
    val lastSession = state.sessions.firstOrNull()
    val olderSessions = if (showOlder) state.sessions.drop(1) else emptyList()
    val activeJobs = state.jobs.filter { it.running || it.needsDecision }
    val finishedJobs = state.jobs.filterNot { it.running || it.needsDecision }
    val shownFinishedJobs = if (showFinished) finishedJobs else emptyList()
    val context = LocalContext.current
    // „OpenCode ↗" on a job row: the console when that thread's link is already known, otherwise the
    // thread itself — opening it is what hydrates the transcript the link sits in.
    val openCode: (String) -> Unit = { id ->
        val url = state.opencodeLinks[id]
        if (url != null) openExternalUrl(context, url) else onOpenThread(id)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "H",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        "Hermes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    StatusText(state.link, state.account)
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(onClick = onNewChat, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.new_chat))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            if (lastSession != null) {
                item(key = "last-session-label") {
                    DrawerSectionLabel(
                        text = stringResource(R.string.last_session),
                        // Nothing to unfold when the newest conversation is the only one.
                        trailing = if (state.sessions.size > 1) {
                            {
                                DrawerLink(
                                    text = stringResource(
                                        if (showOlder) R.string.less else R.string.more,
                                    ),
                                    onClick = { showOlder = !showOlder },
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                item(key = "last-session") {
                    SessionRowItem(
                        session = lastSession,
                        current = lastSession.id == state.currentStoredId,
                        onClick = { onSelectSession(lastSession.id) },
                        onRename = { renaming = lastSession },
                    )
                }
            }
            if (activeJobs.isEmpty()) {
                // No empty header: one muted line keeps the sheet quiet while nothing runs.
                item(key = "active-jobs-empty") {
                    Text(
                        stringResource(R.string.no_active_jobs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp),
                    )
                }
            } else {
                item(key = "active-jobs-label") {
                    DrawerSectionLabel(stringResource(R.string.active_jobs))
                }
                items(activeJobs, key = { "active-job-" + it.key }) { job ->
                    JobGroupItem(
                        job = job,
                        current = job.threads.any { thread -> thread.id == state.currentStoredId },
                        onClick = { onOpenJob(job.key, false) },
                        onOpenCode = openCode,
                    )
                }
            }
            if (finishedJobs.isNotEmpty() || olderSessions.isNotEmpty()) {
                item(key = "history-label") {
                    DrawerSectionLabel(
                        text = stringResource(R.string.history),
                        // Nothing to unfold when every job is still active.
                        trailing = if (finishedJobs.isNotEmpty()) {
                            {
                                DrawerLink(
                                    text = stringResource(
                                        if (showFinished) R.string.less else R.string.more,
                                    ),
                                    onClick = { showFinished = !showFinished },
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                items(shownFinishedJobs, key = { "history-job-" + it.key }) { job ->
                    JobGroupItem(
                        job = job,
                        current = job.threads.any { thread -> thread.id == state.currentStoredId },
                        onClick = { onOpenJob(job.key, false) },
                        onOpenCode = openCode,
                    )
                }
                items(olderSessions, key = { "history-session-" + it.id }) { session ->
                    SessionRowItem(
                        session = session,
                        current = session.id == state.currentStoredId,
                        onClick = { onSelectSession(session.id) },
                        onRename = { renaming = session },
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        TextButton(
            onClick = onSettings,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings), modifier = Modifier.weight(1f))
        }
        Text(
            stringResource(R.string.signed_in_as, state.account.ifBlank { "—" }),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 18.dp, bottom = 14.dp),
        )

        renaming?.let { session ->
            RenameConversationDialog(
                currentTitle = session.title,
                onDismiss = { renaming = null },
                onSave = { title ->
                    renaming = null
                    onRenameSession(session.id, title)
                },
            )
        }
    }
}

/**
 * Rename one conversation: a single field, prefilled with the current title and fully selected so
 * the first keystroke replaces it. Save stays off while the text is blank or unchanged.
 */
@Composable
private fun RenameConversationDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    // The selection is part of the initial value: the field opens with the whole title marked, so
    // typing starts a new name instead of appending to the old one.
    var text by remember {
        mutableStateOf(
            TextFieldValue(currentTitle, selection = TextRange(0, currentTitle.length)),
        )
    }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        // The dialog window is created after the first composition; asking for the keyboard once
        // the field holds focus is what actually raises the IME on every Android version.
        keyboard?.show()
    }
    val trimmed = text.text.trim()
    val canSave = trimmed.isNotEmpty() && trimmed != currentTitle.trim()
    val save = { if (canSave) onSave(trimmed) }
    Dialog(
        onDismissRequest = onDismiss,
        // The keyboard must not cover the buttons: draw behind the system bars and pad by the IME
        // inset, the documented pairing for a dialog with a text field.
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
                    stringResource(R.string.rename_conversation_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.rename_conversation_label)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .focusRequester(focus),
                )
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = save, enabled = canSave) {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerSectionLabel(
    text: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** The small text button next to a section label ("Više" / "Manje"). */
@Composable
private fun DrawerLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun StatusText(link: LinkState, account: String) {
    val (text, color) = when (link) {
        is LinkState.Ready -> stringResource(R.string.status_connected) to MaterialTheme.colorScheme.primary
        is LinkState.Connecting -> stringResource(R.string.status_connecting) to
            MaterialTheme.colorScheme.onSurfaceVariant
        is LinkState.Failed -> stringResource(R.string.status_not_connected) to
            MaterialTheme.colorScheme.error
        else -> stringResource(R.string.status_offline) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (account.isBlank()) {
                text
            } else {
                stringResource(R.string.account_separator, text, account)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
