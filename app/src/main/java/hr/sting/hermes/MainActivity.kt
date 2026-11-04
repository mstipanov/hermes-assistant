package hr.sting.hermes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hr.sting.hermes.ui.ActionPermissionsScreen
import hr.sting.hermes.ui.AudioOnlyScreen
import hr.sting.hermes.ui.ChatScreen
import hr.sting.hermes.ui.HermesTheme
import hr.sting.hermes.ui.OnboardingScreen
import hr.sting.hermes.ui.PermissionCard
import hr.sting.hermes.data.LinkState
import hr.sting.hermes.device.JobNotifier
import hr.sting.hermes.ui.SettingsScreen
import hr.sting.hermes.ui.ThreadChatScreen
import hr.sting.hermes.util.TrustedLaunch
import hr.sting.hermes.device.SystemPermissions

class MainActivity : ComponentActivity() {
    private var pendingListen by mutableStateOf(false)
    /** Job session a notification asked for, opened once the link is up. */
    private var pendingSessionId by mutableStateOf<String?>(null)

    /**
     * Runtime permissions are asked one at a time through this single launcher: Android
     * shows one system dialog per permission, and a device action can need several.
     */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val flow = activePermissionFlow ?: return@registerForActivityResult
        val permission = flow.permissions.getOrNull(flow.index) ?: return@registerForActivityResult
        flow.results[permission] = granted
        flow.index += 1
        if (flow.index < flow.permissions.size) launchNextPermission() else finishPermissionFlow()
    }
    private var activePermissionFlow: PermissionFlow? = null
    private val queuedPermissionFlows = ArrayDeque<PermissionFlow>()

    private class PermissionFlow(
        val id: Long,
        val permissions: List<String>,
        val onDone: (Map<String, Boolean>) -> Unit,
    ) {
        val results = LinkedHashMap<String, Boolean>()
        var index = 0
    }

    private val core get() = (application as HermesApp).core

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The controller cannot call shouldShowRequestPermissionRationale; without this the
        // permission card cannot tell "Android will ask now" from "Android blocked it".
        core.shouldShowRationale = { permission -> shouldShowRequestPermissionRationale(permission) }
        val launchedFromLauncher = intent?.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        // Untrusted intents (any app can start an exported activity) must not be
        // able to open the microphone; only in-process components set this flag.
        val trustedListen = TrustedLaunch.consumeListen()
        pendingListen = trustedListen || (launchedFromLauncher && core.ui.value.settings.listenOnOpen)
        // Read on every create, not just a cold one: an activity restored after the process was
        // killed is re-created with the notification's intent, and the tap must still open the job.
        pendingSessionId = announcedSession(intent)
        if (pendingListen) showOverLockScreen()
        setContent {
            HermesTheme {
                val state by core.ui.collectAsStateWithLifecycle()
                var mode by rememberSaveable {
                    mutableStateOf(core.ui.value.settings.defaultView)
                }
                // The chat is replaced in composition by a job thread. Remember its saveable state
                // — the job sheet's scroll position and the drawer's section toggles — so coming
                // back from a thread resumes the list where it was instead of rebuilding it.
                val chatState = rememberSaveableStateHolder()

                // The single place a system permission dialog is launched from.
                val permissionRequest = state.permissionRequest
                LaunchedEffect(permissionRequest?.id) {
                    val request = permissionRequest ?: return@LaunchedEffect
                    startPermissionFlow(
                        PermissionFlow(request.id, request.permissions) { results ->
                            core.onPermissionsResult(request.id, results)
                        },
                    )
                }

                // A fresh install starts with notifications off; ask once, quietly.
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        startPermissionFlow(
                            PermissionFlow(
                                -1L,
                                listOf(Manifest.permission.POST_NOTIFICATIONS),
                            ) { },
                        )
                    }
                }

                LaunchedEffect(state.settings.defaultView) {
                    mode = state.settings.defaultView
                }
                LaunchedEffect(mode) { core.setUiMode(mode) }

                // Handing the job bundle to the server must show the conversation the agent is
                // about to work in, even when the app was sitting on the orb.
                var handledChatRequest by rememberSaveable { mutableIntStateOf(0) }
                LaunchedEffect(state.chatRequestVersion) {
                    if (state.chatRequestVersion > handledChatRequest) {
                        handledChatRequest = state.chatRequestVersion
                        mode = "chat"
                    }
                }

                // Cold start: let the controller pick its initial session first. Otherwise the
                // two resumes (last session vs. the notified job) race and either can win.
                val sessionSettled = state.currentRuntimeId != null ||
                    state.currentStoredId != null ||
                    state.error != null
                LaunchedEffect(pendingSessionId, state.configured, state.link, sessionSettled) {
                    val jobId = pendingSessionId ?: return@LaunchedEffect
                    if (!state.configured || state.link !is LinkState.Ready || !sessionSettled) {
                        return@LaunchedEffect
                    }
                    // The tap must land on the job, not on whatever screen happened to be open.
                    if (state.showSettings) core.closeSettings()
                    if (state.showActionPermissions) core.closeActionPermissions()
                    if (state.showOnboarding) core.closeOnboarding()
                    pendingSessionId = null
                    // A job thread is its own screen on top of the chat: opening it must not switch
                    // the session the user was talking in, but back from a notification's thread
                    // lands on the conversation, never on the orb or a list left open earlier.
                    mode = "chat"
                    core.openThread(jobId)
                }

                LaunchedEffect(state.link, pendingListen, state.configured) {
                    if (pendingListen && state.configured && state.link is LinkState.Ready) {
                        // A rotation / relaunch must not steal audio focus from an
                        // answer that is still being spoken or a turn that is running.
                        if (state.running || state.voiceState != "idle") {
                            pendingListen = false
                        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingListen = false
                            core.startVoice()
                        } else {
                            startPermissionFlow(
                                PermissionFlow(-1L, listOf(Manifest.permission.RECORD_AUDIO)) { results ->
                                    if (results[Manifest.permission.RECORD_AUDIO] == true) {
                                        pendingListen = false
                                        core.startVoice()
                                    }
                                },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    val openThread = state.thread
                    when {
                        state.showActionPermissions -> ActionPermissionsScreen(
                            state = state,
                            onBack = core::closeActionPermissions,
                            onPolicy = core::setActionPolicy,
                            onRequestPermission = core::requestPermissions,
                        )

                        state.showOnboarding -> OnboardingScreen(
                            state = state,
                            onTest = core::testConnection,
                            onSave = core::saveSettings,
                        )

                        // A job thread is a screen of its own: full-screen chat with a back arrow, on
                        // top of the home conversation. The orb is never drawn while one is open, so
                        // a thread's last reply can never reach it.
                        openThread != null -> ThreadChatScreen(
                            state = state,
                            thread = openThread,
                            onBack = core::closeThread,
                            onConnect = core::connect,
                            onInput = core::updateInput,
                            onSend = { core.sendMessage() },
                            onStop = core::interrupt,
                            onApprove = core::approve,
                            onConfirmDeviceAction = core::confirmDeviceAction,
                            onClarify = core::answerClarify,
                            onDismissRequest = core::dismissRequest,
                            onClearMessage = core::clearError,
                            onRemoveQueued = core::removeQueued,
                            onFileRetry = core::retryFile,
                            onLoadOlder = core::loadOlderMessages,
                            onRefreshHistory = core::refreshTranscript,
                        )

                        state.showSettings -> SettingsScreen(
                            state = state,
                            onSave = core::saveSettings,
                            onClose = core::closeSettings,
                            onLogout = core::logout,
                            onTest = core::testConnection,
                            onReconnect = core::connect,
                            onApplyVoice = core::applyVoiceSettings,
                            onTestMic = core::testMicrophone,
                            onTestWake = core::testWakeWord,
                            onTestTts = core::testTts,
                            onCheckUpdate = core::checkForUpdates,
                            onInstallUpdate = core::installUpdate,
                            onSetUpdateChannel = core::setUpdateChannel,
                            onOpenActionPermissions = core::openActionPermissions,
                            onInstallBootstrap = core::installJobBundle,
                        )

                        mode == "chat" -> chatState.SaveableStateProvider("chat") {
                            ChatScreen(
                                state = state,
                                onConnect = core::connect,
                                onNewChat = core::newChat,
                                onSelectSession = { id, fromDrawer -> core.selectSession(id, fromDrawer) },
                                onRenameSession = core::renameSession,
                                onOpenThread = { id, from -> core.openThread(id, from) },
                                onOpenJob = { key, fromDrawer -> core.openJob(key, fromDrawer) },
                                onCloseJob = core::closeJob,
                                onOpenDrawer = core::openDrawer,
                                onCloseDrawer = core::closeDrawer,
                                onCreateJobThread = core::createJobThread,
                                onOpenSettings = core::openSettings,
                                onInput = core::updateInput,
                                onSend = { core.sendMessage() },
                                onStop = core::interrupt,
                                onMic = core::startVoice,
                                onFinishVoice = core::finishVoice,
                                onApprove = core::approve,
                                onConfirmDeviceAction = core::confirmDeviceAction,
                                onClarify = core::answerClarify,
                                onDismissRequest = core::dismissRequest,
                                onClearMessage = core::clearError,
                                onEnableWakeWord = core::enableWakeWord,
                                onStartVoiceService = core::startVoiceService,
                                onAddAttachment = core::addAttachment,
                                onRemoveAttachment = core::removeAttachment,
                                onRemoveQueued = core::removeQueued,
                                onFileRetry = core::retryFile,
                                onLoadOlder = core::loadOlderMessages,
                                onRefreshHistory = core::refreshTranscript,
                                onBackToVoice = {
                                    if (state.sessionFromDrawer) {
                                        // The conversation was picked in the sessions drawer: one
                                        // press reveals that drawer again, the next one closes it.
                                        core.openDrawer()
                                    } else {
                                        core.stopVoice()
                                        mode = "voice"
                                    }
                                },
                            )
                        }

                        else -> AudioOnlyScreen(
                            state = state,
                            onOrb = {
                                when {
                                    state.voiceState == "listening" && state.manualCapture ->
                                        core.finishVoice()

                                    state.voiceState == "listening" ||
                                        state.voiceState == "transcribing" -> core.stopVoice()

                                    state.voiceState == "idle" -> core.startVoice()
                                    else -> core.interrupt()
                                }
                            },
                            onStopListening = core::stopVoice,
                            onStop = core::interrupt,
                            onSpeakLast = core::speakText,
                            onOpenChat = { mode = "chat" },
                            onOpenSettings = core::openSettings,
                            onConnect = core::connect,
                            onFinishVoice = core::finishVoice,
                            onMicModeChange = core::setMicMode,
                            onApprove = core::approve,
                            onConfirmDeviceAction = core::confirmDeviceAction,
                            onClearMessage = core::clearError,
                        )
                    }

                    // One card for every screen: a missing permission must be fixable from the
                    // orb, a job thread or Settings without hunting for the chat first.
                    state.permissionPrompt?.let { prompt ->
                        PermissionCard(
                            prompt = prompt,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 16.dp),
                            onGrant = { core.requestPermissions(prompt.permissions) },
                            onOpenSettings = { SystemPermissions.openAppSettings(this@MainActivity) },
                            onDismiss = core::dismissPermissionPrompt,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // A permission granted on a system page (or the app's settings) lands here; the
        // controller re-runs the parked action and refreshes the Settings rows.
        core.onActivityResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        announcedSession(intent)?.let { pendingSessionId = it }
        val fromLauncher = intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        if (TrustedLaunch.consumeListen() ||
            (fromLauncher && (application as HermesApp).core.ui.value.settings.listenOnOpen)
        ) {
            pendingListen = true
            showOverLockScreen()
        }
    }

    /**
     * The job session this intent asks to open, or null.
     *
     * MainActivity is exported, so the extra is honoured only for a session this app itself
     * announced in a notification ([JobNotifier]): a crafted intent must not be able to steer
     * the chat into an arbitrary conversation.
     */
    private fun announcedSession(intent: Intent?): String? {
        val sessionId = intent?.getStringExtra(JobNotifier.EXTRA_SESSION_ID)?.trim().orEmpty()
        if (sessionId.isEmpty()) return null
        return sessionId.takeIf { TrustedLaunch.isAnnouncedSession(this, it) }
    }

    /** One flow at a time; a request that arrives during another waits its turn. */
    private fun startPermissionFlow(flow: PermissionFlow) {
        if (activePermissionFlow != null) {
            queuedPermissionFlows.addLast(flow)
            return
        }
        activePermissionFlow = flow
        launchNextPermission()
    }

    private fun launchNextPermission() {
        val flow = activePermissionFlow ?: return
        val permission = flow.permissions.getOrNull(flow.index)
        if (permission == null) {
            finishPermissionFlow()
            return
        }
        runCatching { permissionLauncher.launch(permission) }.onFailure {
            // No activity to host the dialog (or an already-granted permission): report an
            // honest "not granted" and move on instead of stalling the flow.
            flow.results[permission] = checkSelfPermission(permission) ==
                PackageManager.PERMISSION_GRANTED
            flow.index += 1
            if (flow.index < flow.permissions.size) launchNextPermission() else finishPermissionFlow()
        }
    }

    private fun finishPermissionFlow() {
        val flow = activePermissionFlow ?: return
        activePermissionFlow = null
        flow.onDone(flow.results)
        queuedPermissionFlows.removeFirstOrNull()?.let { next ->
            activePermissionFlow = next
            launchNextPermission()
        }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

}
