package hr.sting.hermes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import hr.sting.hermes.R
import hr.sting.hermes.data.ApprovalPrompt
import hr.sting.hermes.data.ChatMessage
import hr.sting.hermes.data.ClarifyPrompt
import hr.sting.hermes.data.DeviceActionPrompt
import hr.sting.hermes.data.FileTransfer
import hr.sting.hermes.data.FileTransferState
import hr.sting.hermes.data.MessageOrigin
import hr.sting.hermes.data.MessageRole
import hr.sting.hermes.data.PermissionPrompt
import hr.sting.hermes.data.SessionRow
import hr.sting.hermes.data.httpLinks
import java.util.Date
import java.util.Locale

@Composable
fun MessageBubble(message: ChatMessage, onFileRetry: (String) -> Unit = {}) {
    // A gateway internal event is machinery the user did not write: it never becomes a user bubble.
    if (message.internal) {
        InternalEventRow(message)
        return
    }
    when (message.role) {
        MessageRole.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                modifier = Modifier.fillMaxWidth(0.86f),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    // How this message was made, above the user's own words: an unexplained bubble
                    // ("I never wrote that") is answerable at a glance. History has no provenance —
                    // `unknown` renders nothing at all, not a guessed label.
                    originLabel(message.origin)?.let { label ->
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.62f),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    SelectionContainer {
                        Text(
                            text = linkifiedText(message.text),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        MessageRole.ASSISTANT -> Row(modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                modifier = Modifier.fillMaxWidth(0.94f),
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    SelectionContainer {
                        Column {
                            if (message.reasoning.isNotBlank()) {
                                ReasoningBlock(message.reasoning)
                                Spacer(Modifier.height(6.dp))
                            }
                            if (message.text.isBlank() && message.streaming) {
                                TypingDots()
                            } else {
                                MarkdownLite(message.text)
                            }
                        }
                    }
                }
            }
        }

        MessageRole.TOOL -> ToolCard(message)

        MessageRole.FILE -> FileCard(message, onFileRetry)

        MessageRole.SYSTEM -> SelectionContainer {
            Text(
                text = message.text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * The muted line above a user message: how it was made. `null` for [MessageOrigin.UNKNOWN] — the
 * gateway stores no provenance, so a message read back from history must not claim one.
 */
@Composable
private fun originLabel(origin: MessageOrigin): String? = when (origin) {
    MessageOrigin.TYPED -> stringResource(R.string.origin_typed)
    MessageOrigin.VOICE -> stringResource(R.string.origin_voice)
    MessageOrigin.QUEUED -> stringResource(R.string.origin_queued)
    MessageOrigin.THREAD -> stringResource(R.string.origin_thread)
    MessageOrigin.UNKNOWN -> null
}

/**
 * A gateway internal event: a background process or a delegation completion that re-entered the
 * session as a user turn so the agent would wake up. It is left-aligned and quiet — never the
 * green user bubble — and only its first line is open by default; the rest is a monospace block
 * behind a toggle, so the user can still see what woke the agent without the transcript shouting.
 */
@Composable
private fun InternalEventRow(message: ChatMessage) {
    var expanded by remember(message.id) { mutableStateOf(false) }
    val lines = remember(message.id) {
        message.text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
    }
    val headline = lines.firstOrNull().orEmpty()
    val details = lines.drop(1).joinToString("\n")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        Icon(
            imageVector = Icons.Filled.Settings,
            contentDescription = stringResource(R.string.internal_event),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier
                .padding(top = 2.dp)
                .size(14.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.internal_event),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (details.isNotBlank()) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.hide_details else R.string.show_details,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { expanded = !expanded },
                )
                AnimatedVisibility(visible = expanded) {
                    SelectionContainer {
                        Text(
                            text = details,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileCard(message: ChatMessage, onRetry: (String) -> Unit) {
    val file = message.file ?: return
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = fileSubtitle(file),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (file.state == FileTransferState.DOWNLOADING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            if (file.caption.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(text = file.caption, style = MaterialTheme.typography.bodyMedium)
            }
            if (file.state == FileTransferState.FAILED && !file.error.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = file.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            when (file.state) {
                FileTransferState.READY -> Row(modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = { openSavedFile(context, file) }) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.open))
                    }
                    TextButton(onClick = { shareSavedFile(context, file) }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.share))
                    }
                }

                FileTransferState.FAILED -> Row(modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = { onRetry(message.id) }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.retry))
                    }
                }

                FileTransferState.DOWNLOADING -> Unit
            }
        }
    }
}

@Composable
private fun fileSubtitle(file: FileTransfer): String {
    val size = if (file.size > 0) formatFileSize(file.size) else ""
    return when (file.state) {
        FileTransferState.DOWNLOADING -> listOf(
            stringResource(R.string.downloading_from_hermes),
            size,
        ).filter { it.isNotBlank() }.joinToString(" · ")

        FileTransferState.READY -> listOf(size, file.location.orEmpty())
            .filter { it.isNotBlank() }.joinToString(" · ")

        FileTransferState.FAILED -> stringResource(R.string.download_failed)
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

private fun openSavedFile(context: Context, file: FileTransfer) {
    val uri = file.localUri?.let(Uri::parse) ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, file.mimeType.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, context.getString(R.string.no_app_to_open), Toast.LENGTH_SHORT)
                .show()
        }
}

private fun shareSavedFile(context: Context, file: FileTransfer) {
    val uri = file.localUri?.let(Uri::parse) ?: return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = file.mimeType.ifBlank { "*/*" }
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.share_file))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        Toast.makeText(context, context.getString(R.string.sharing_unavailable), Toast.LENGTH_SHORT).show()
    }
}

/**
 * [text] with every http/https URL drawn as a link: underlined in the accent colour, and a tap hands
 * it to the browser. Nothing else changes — the bubble stays inside a SelectionContainer, so
 * long-press still starts a text selection and only a tap on the URL is a new gesture.
 *
 * The annotation carries its own listener rather than Compose's default `UriHandler`, so the launch
 * is a plain [Intent.ACTION_VIEW] this app can log and test, and a device with nothing to open it
 * shows a toast instead of throwing. The text keeps its natural wrapping: a long console URL breaks
 * across lines inside the bubble instead of running off the edge.
 */
@Composable
private fun linkifiedText(
    text: String,
    linkColor: Color = MaterialTheme.colorScheme.primary,
): AnnotatedString {
    val context = LocalContext.current
    return remember(text, linkColor, context) {
        val links = httpLinks(text)
        if (links.isEmpty()) {
            AnnotatedString(text)
        } else {
            val styles = TextLinkStyles(
                style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
            )
            buildAnnotatedString {
                var cursor = 0
                for (span in links) {
                    append(text.substring(cursor, span.start))
                    withLink(
                        LinkAnnotation.Url(
                            url = span.url,
                            styles = styles,
                            linkInteractionListener = object : LinkInteractionListener {
                                override fun onClick(link: LinkAnnotation) {
                                    val url = (link as? LinkAnnotation.Url)?.url ?: return
                                    openExternalUrl(context, url)
                                }
                            },
                        ),
                    ) {
                        append(span.url)
                    }
                    cursor = span.end
                }
                append(text.substring(cursor))
            }
        }
    }
}

/**
 * Hand [url] to whatever the system opens http(s) links with — the browser, or the app the user
 * chose for that host. Only http/https reach the intent: the linkifier and the console chip filter
 * first, and this re-checks so a future caller cannot smuggle another scheme through a tap.
 */
internal fun openExternalUrl(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return
    val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, context.getString(R.string.link_open_failed), Toast.LENGTH_SHORT)
                .show()
        }
}

@Composable
private fun MarkdownLite(text: String) {
    val chunks = text.split("```")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        chunks.forEachIndexed { index, chunk ->
            if (chunk.isBlank()) return@forEachIndexed
            if (index % 2 == 1) {
                Surface(
                    color = Color(0xFF090D11),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = chunk.trim('\n'),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            } else {
                Text(
                    text = linkifiedText(chunk.trim()),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun ReasoningBlock(text: String) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier.clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.reasoning),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun TypingDots() {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == 1) 8.dp else 6.dp)
                    .background(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f + index * 0.2f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun ToolCard(message: ChatMessage) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (message.toolDone) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = message.toolName ?: stringResource(R.string.tool_fallback),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            message.toolContext?.takeIf { it.isNotBlank() }?.let { context ->
                Text(
                    text = context,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = if (expanded) 12 else 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (expanded) {
                message.toolResult?.takeIf { it.isNotBlank() }?.let { result ->
                    Text(
                        text = result.take(4000),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ApprovalCard(prompt: ApprovalPrompt, onChoice: (String) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.approval_required),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (prompt.description.isNotBlank()) {
                Text(
                    prompt.description,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (prompt.command.isNotBlank()) {
                Surface(
                    color = Color(0xFF090D11),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                ) {
                    Text(
                        prompt.command,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                val allowed = prompt.choices.ifEmpty { listOf("once", "deny") }
                if ("once" in allowed) {
                    Button(onClick = { onChoice("once") }) {
                        Text(stringResource(R.string.allow_once))
                    }
                }
                if ("session" in allowed && prompt.allowSession) {
                    TextButton(onClick = { onChoice("session") }) {
                        Text(stringResource(R.string.allow_session))
                    }
                }
                if ("always" in allowed && prompt.allowPermanent) {
                    TextButton(onClick = { onChoice("always") }) {
                        Text(stringResource(R.string.allow_always))
                    }
                }
                TextButton(onClick = { onChoice("deny") }) {
                    Text(stringResource(R.string.deny), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun DeviceActionCard(
    prompt: DeviceActionPrompt,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.device_action_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                prompt.description.ifBlank { prompt.action },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                stringResource(R.string.device_action_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Button(onClick = onAllow) { Text(stringResource(R.string.allow)) }
                TextButton(onClick = onDeny) {
                    Text(stringResource(R.string.deny), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/**
 * Android's own dialog is the only way to grant a runtime permission, so this card stays
 * small: the human name, what it is for, and one button that fires the system prompt.
 * When Android refuses to ask again the same button opens the app's settings page, and the
 * wording says so — a button that silently does nothing is worse than no button.
 */
@Composable
fun PermissionCard(
    prompt: PermissionPrompt,
    modifier: Modifier = Modifier,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.permission_card_title, prompt.permissionName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                prompt.purpose,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                stringResource(
                    if (prompt.blocked) {
                        R.string.permission_card_blocked
                    } else {
                        R.string.permission_card_first_time
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                Button(onClick = if (prompt.blocked) onOpenSettings else onGrant) {
                    Text(
                        stringResource(
                            if (prompt.blocked) {
                                R.string.permission_card_open_settings
                            } else {
                                R.string.permission_card_grant
                            },
                        ),
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.permission_card_later))
                }
            }
        }
    }
}

/**
 * The clarify card: a fixed header, a scrollable middle and a pinned footer.
 *
 * It used to be one Column with neither a height limit nor scrolling, so a four-question prompt
 * pushed the last question and both buttons below the dialog's edge and the user could not submit
 * or dismiss it. The card is now capped at 90% of the window (minus the navigation bar and the
 * keyboard, whichever is taller) and every question scrolls inside it, so the footer is always
 * reachable — also while a free-text answer has the keyboard open.
 */
@Composable
fun ClarifyDialog(prompt: ClarifyPrompt, onSubmit: (Map<String, String?>) -> Unit, onDismiss: () -> Unit) {
    var answers by remember(prompt.frameId) { mutableStateOf<Map<String, String?>>(emptyMap()) }
    val scroll = rememberScrollState()
    val answered = prompt.questions.count { !answers[it.qid].isNullOrBlank() }
    Dialog(onDismissRequest = onDismiss) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                // Navigation bar and keyboard (whichever is taller): the card shrinks with the
                // keyboard instead of letting it cover the buttons.
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.9f),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 1. Fixed header.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.clarify_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            stringResource(R.string.clarify_answered, answered, prompt.questions.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    // 2. Scrollable middle: `fill = false` keeps a short prompt compact, and the
                    // weighted cap is what makes a long one scroll instead of overflow.
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(scroll)
                            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
                    ) {
                        prompt.questions.forEachIndexed { index, question ->
                            if (index > 0) Spacer(Modifier.height(14.dp))
                            Text(question.question, style = MaterialTheme.typography.bodyMedium)
                            if (question.choices.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    question.choices.forEach { choice ->
                                        val selected = answers[question.qid] == choice
                                        ClarifyChoiceRow(
                                            label = choice,
                                            selected = selected,
                                            onSelect = {
                                                answers = answers +
                                                    (question.qid to if (selected) null else choice)
                                            },
                                        )
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = answers[question.qid].orEmpty(),
                                    onValueChange = { answers = answers + (question.qid to it) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                    minLines = 1,
                                    maxLines = 4,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    // 3. Pinned footer.
                    Row(
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 10.dp),
                    ) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                        Spacer(Modifier.width(6.dp))
                        Button(onClick = { onSubmit(answers) }) { Text(stringResource(R.string.send)) }
                    }
                }
            }
        }
    }
}

/**
 * One choice of a clarify question as a full-width row: a long label wraps instead of being
 * clipped horizontally, which a wrapping row of chips cannot promise on a narrow screen.
 */
@Composable
private fun ClarifyChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (selected) colors.primary else colors.outline.copy(alpha = 0.5f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * One conversation row in the session sheet: tap opens it, a long press opens the row menu
 * („Preimenuj").
 *
 * Only ordinary conversations get [onRename]. A job thread's title is `⚙ <job> · <thread>` and the
 * app parses that back into the job and thread names (parseJobThreadTitle) to group the „Zadaci"
 * list, so renaming one would break the grouping — those rows keep the plain tap and no menu.
 */
@Composable
fun SessionRowItem(
    session: SessionRow,
    current: Boolean,
    onClick: () -> Unit,
    onRename: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Surface(
            color = if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (onRename == null) null else ({ menuOpen = true }),
                ),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    session.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (session.preview.isNotBlank()) {
                    Text(
                        session.preview,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (session.needsDecision) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                val messages = pluralStringResource(
                    R.plurals.message_count,
                    session.messageCount,
                    session.messageCount,
                )
                val telegram = if (session.source.equals("telegram", ignoreCase = true)) {
                    " · " + stringResource(R.string.telegram_label)
                } else {
                    ""
                }
                val job = when {
                    !session.isJob -> ""
                    session.running -> " · " + stringResource(R.string.job_running)
                    session.needsDecision -> " · " + stringResource(R.string.job_decision)
                    else -> " · " + stringResource(R.string.job_done)
                }
                Text(
                    relativeTime(context, session.startedAt.toLong()) + " · " + messages + telegram + job,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (onRename != null) {
            // Anchored to the row: the menu covers the row the finger is on, not the whole sheet.
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.rename)) },
                    onClick = {
                        menuOpen = false
                        onRename()
                    },
                )
            }
        }
    }
}

internal fun relativeTime(context: Context, epochSeconds: Long): String {
    if (epochSeconds <= 0) return ""
    val now = System.currentTimeMillis() / 1000
    val diff = (now - epochSeconds).coerceAtLeast(0)
    return when {
        diff < 60 -> context.getString(R.string.time_now)
        diff < 3600 -> "${diff / 60} min"
        diff < 86_400 -> "${diff / 3600} h"
        diff < 7 * 86_400 -> "${diff / 86_400} d"
        else -> java.text.DateFormat.getDateInstance(
            java.text.DateFormat.MEDIUM,
            Locale.getDefault(),
        ).format(Date(epochSeconds * 1000))
    }
}
