package hr.sting.hermes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hr.sting.hermes.data.SessionRow
import hr.sting.hermes.data.groupJobs
import hr.sting.hermes.data.toSessionRow
import hr.sting.hermes.ui.HermesTheme
import hr.sting.hermes.ui.JobGroupItem
import hr.sting.hermes.ui.ThreadRow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Debug-only host for the engine mark on job rows and thread rows: the same [JobGroupItem] the
 * drawer renders and the same [ThreadRow] the job screen lists, fed from session-list JSON through
 * the real [toSessionRow]/[groupJobs] pipeline.
 *
 * It exists because the mark only appears on a thread the `hermes-job` wrapper ran through the
 * OpenCode CLI, and creating one for a screenshot would put a fake job in his real task list:
 *
 * ```
 * adb shell am start -n hr.sting.hermes/.EnginePreviewActivity
 * ```
 *
 * Both states render side by side exactly as they do in the app: "⚙ Migracija · baza [opencode]"
 * (chip) and plain "⚙ Tetris · razvoj" (no chip).
 */
class EnginePreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HermesTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    EnginePreview()
                }
            }
        }
    }
}

@Composable
private fun EnginePreview() {
    val now = System.currentTimeMillis() / 1000.0
    val jobs = groupJobs(
        listOf(
            row(
                id = "opencode-baza",
                title = "⚙ Migracija · baza [opencode]",
                preview = "Indeksi prebačeni, shema provjerena.",
                startedAt = now - 120,
            ),
            row(
                id = "migracija-api",
                title = "⚙ Migracija · API",
                preview = "Testovi prolaze.",
                startedAt = now - 900,
            ),
            row(
                id = "tetris-razvoj",
                title = "⚙ Tetris · razvoj",
                preview = "Čeka tvoju odluku o fontu.",
                startedAt = now - 1800,
            ),
        ),
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SectionLabel("Job rows (drawer)")
        jobs.forEach { job -> JobGroupItem(job = job, current = false, onClick = {}) }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Spacer(Modifier.height(10.dp))
        SectionLabel("Thread rows of ⚙ Migracija")
        jobs.firstOrNull { it.name == "Migracija" }?.threads?.forEach { thread ->
            ThreadRow(thread = thread, current = false, onClick = {})
        }
        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        Spacer(Modifier.height(10.dp))
        SectionLabel("Thread rows of a Hermes job")
        jobs.firstOrNull { it.name == "Tetris" }?.threads?.forEach { thread ->
            ThreadRow(thread = thread, current = false, onClick = {})
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, bottom = 2.dp),
    )
}

/** One `session.list` row, shaped like the gateway's payload and mapped the way the app maps it. */
private fun row(id: String, title: String, preview: String, startedAt: Double): SessionRow =
    buildJsonObject {
        put("id", id)
        put("title", title)
        put("preview", preview)
        put("started_at", startedAt)
        put("message_count", 4)
        put("source", "mobile")
        put("ended_at", startedAt + 60)
        put("last_activity_at", startedAt + 30)
    }.toSessionRow(nowSeconds = startedAt + 61)
