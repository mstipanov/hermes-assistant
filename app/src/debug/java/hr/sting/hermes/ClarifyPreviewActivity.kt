package hr.sting.hermes

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import hr.sting.hermes.data.ClarifyPrompt
import hr.sting.hermes.data.ClarifyQuestion
import hr.sting.hermes.ui.ClarifyDialog
import hr.sting.hermes.ui.HermesTheme

/**
 * Debug-only host for the clarify card (the pattern [KwsDiagActivity] established: an activity in
 * `src/debug`, so it never reaches a release APK).
 *
 * It renders the shared [ClarifyDialog] with the payload that used to overflow the screen — four
 * questions with three long choices each — so scrolling and the pinned footer can be checked
 * without an agent on the other end:
 *
 * ```
 * adb shell am start -n hr.sting.hermes/.ClarifyPreviewActivity
 * ```
 */
class ClarifyPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // `--ez freetext true` appends a free-text question, so the footer can be checked with the
        // keyboard open (that is the case the insets padding exists for).
        val prompt = if (intent?.getBooleanExtra(EXTRA_FREE_TEXT, false) == true) {
            previewClarifyPrompt.copy(
                questions = previewClarifyPrompt.questions + ClarifyQuestion(
                    qid = "q5",
                    question = "Imaš li dodatni komentar?",
                    choices = emptyList(),
                    multiSelect = false,
                ),
            )
        } else {
            previewClarifyPrompt
        }
        setContent {
            HermesTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                ClarifyDialog(
                    prompt = prompt,
                    onSubmit = { answers ->
                        Toast.makeText(
                            this,
                            "answered ${answers.count { !it.value.isNullOrBlank() }} of " +
                                "${prompt.questions.size}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    private companion object {
        const val EXTRA_FREE_TEXT = "freetext"
    }
}

/** The prompt from the bug report: four questions, three long options each. */
val previewClarifyPrompt = ClarifyPrompt(
    frameId = "debug-clarify-preview",
    questions = listOf(
        ClarifyQuestion(
            qid = "q1",
            question = "Kako da kategoriziram dizajne?",
            choices = listOf(
                "Po vrsti proizvoda: majice, hoodice, plakati i ostalo",
                "Po stilu: minimalistički, retro, tipografija i ilustracija",
                "Po sezoni ili kolekciji: proljeće/ljeto, jesen/zima",
            ),
            multiSelect = false,
        ),
        ClarifyQuestion(
            qid = "q2",
            question = "Koje formate da izvozim za svaki dizajn?",
            choices = listOf(
                "SVG i PNG s transparentnom pozadinom za tisak i web",
                "Vektorski PDF za velike formate i print-on-demand",
                "JPG u 300 dpi za društvene mreže i marketplace",
            ),
            multiSelect = false,
        ),
        ClarifyQuestion(
            qid = "q3",
            question = "Gdje objavljujemo?",
            choices = listOf(
                "Samo u web shopu, kao zasebnu kategoriju dizajnova",
                "Etsy i Redbubble, s linkom natrag na vlastiti shop",
                "Društvene mreže s linkom u profilu do shopa",
            ),
            multiSelect = false,
        ),
        ClarifyQuestion(
            qid = "q4",
            question = "Čime da počnem?",
            choices = listOf(
                "Sredim postojeće dizajne u jednu mapu s konzistentnim nazivima",
                "Napravim listu ideja i odaberem deset najboljih za izvoz",
                "Pripremim mockupove i tekstove za objavu, pa onda izvoz",
            ),
            multiSelect = false,
        ),
    ),
)

@Preview(showBackground = true, widthDp = 380, heightDp = 780)
@Composable
private fun ClarifyPreview() {
    HermesTheme {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        ClarifyDialog(prompt = previewClarifyPrompt, onSubmit = {}, onDismiss = {})
    }
}
