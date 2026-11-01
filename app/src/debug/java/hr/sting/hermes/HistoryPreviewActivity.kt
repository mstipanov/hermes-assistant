package hr.sting.hermes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import hr.sting.hermes.data.ChatMessage
import hr.sting.hermes.data.MessageRole
import hr.sting.hermes.ui.HermesTheme
import hr.sting.hermes.ui.MessageList

/**
 * Debug-only host for the transcript's history row — the same `MessageList` the chat and a job
 * thread render, with the stored-history state pinned instead of loaded from a server.
 *
 * It exists because the row's three faces are otherwise only reachable by staging a real REST read,
 * a real one in flight and a real failure against a live dashboard:
 *
 * ```
 * adb shell am start -n hr.sting.hermes/.HistoryPreviewActivity                 # "Učitaj starije"
 * adb shell am start -n hr.sting.hermes/.HistoryPreviewActivity --ez loading true  # spinner
 * adb shell am start -n hr.sting.hermes/.HistoryPreviewActivity --ez failed true   # honest line
 * ```
 */
class HistoryPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val loading = intent?.getBooleanExtra(EXTRA_LOADING, false) == true
        val failed = intent?.getBooleanExtra(EXTRA_FAILED, false) == true
        setContent {
            HermesTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MessageList(
                        messages = previewMessages,
                        onFileRetry = {},
                        conversationKey = "history-preview",
                        hasMore = !failed,
                        loadingOlder = loading,
                        historyFailed = failed,
                        onLoadOlder = {},
                        onRefresh = {},
                    )
                }
            }
        }
    }

    private companion object {
        const val EXTRA_LOADING = "loading"
        const val EXTRA_FAILED = "failed"

        val previewMessages = listOf(
            ChatMessage(
                id = "preview-1",
                role = MessageRole.USER,
                text = "Napravi igru s vijcima i pločama.",
            ),
            ChatMessage(
                id = "preview-2",
                role = MessageRole.ASSISTANT,
                text = "Krećem — prvo model, pa logika, pa UI. Ploča pada kad izvadiš zadnji vijak.",
            ),
            ChatMessage(
                id = "preview-3",
                role = MessageRole.TOOL,
                toolName = "terminal",
                toolResult = "BUILD SUCCESSFUL in 6s",
                toolDone = true,
            ),
            ChatMessage(
                id = "preview-4",
                role = MessageRole.ASSISTANT,
                text = "Gotovo: v2 je instaliran i odigran na emulatoru.",
            ),
        )
    }
}
