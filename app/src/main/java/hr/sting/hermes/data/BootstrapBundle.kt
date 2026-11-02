package hr.sting.hermes.data

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * The message that hands the app's own task machinery to the connected Hermes.
 *
 * Wrapping the text in a type keeps the byte size (what actually travels over the gateway) next to
 * the text, and keeps the "too big" decision out of the UI: [BootstrapBundle.plan] builds the body
 * exactly once and returns either a ready [MessageBody] or the reason it was not sent.
 */
data class MessageBody(val text: String) {
    val byteSize: Int get() = text.toByteArray(Charsets.UTF_8).size
}

sealed interface BootstrapPlan {
    val version: String

    /** A complete message, small enough to send. */
    data class Ready(
        override val version: String,
        val body: MessageBody,
        val files: List<String>,
    ) : BootstrapPlan

    /** The bundle exists but its base64 body would be an unreasonably large chat message. */
    data class TooLarge(
        override val version: String,
        val bodyBytes: Int,
        val limitBytes: Int,
    ) : BootstrapPlan

    /** The APK carries no usable bundle (a build that skipped syncBootstrap, or a read error). */
    data class Failed(
        override val version: String = "",
        val reason: String,
    ) : BootstrapPlan
}

/**
 * Builds a tar.gz of the files shipped in `assets/bootstrap` and wraps it in one user message.
 *
 * The archive is produced here instead of at build time so `bootstrap/` stays the only copy of the
 * scripts: the APK carries the files, and the message is just those bytes, base64-encoded. There is
 * no upload endpoint and no new network path — this text goes through `prompt.submit` like any
 * message the user types.
 */
object BootstrapBundle {
    const val ASSET_DIR = "bootstrap"
    const val MAX_MESSAGE_BYTES = 90 * 1024

    /** Every file in `bootstrap/`; keep this list in the same order for a byte-stable archive. */
    private val FILES = listOf(
        "hermes-job",
        "SKILL.md",
        "hermes-job-bridge.js",
        "session-list-ended-at.patch",
        "INSTALL.md",
        "VERSION",
        "install.sh",
    )

    private val EXECUTABLE = setOf("hermes-job", "install.sh")

    fun plan(context: Context): BootstrapPlan {
        val version = runCatching { read(context, "VERSION").trim() }.getOrDefault("")
        val assets = runCatching {
            FILES.associateWith { name -> read(context, name).toByteArray(Charsets.UTF_8) }
        }.getOrElse { error ->
            return BootstrapPlan.Failed(version, error.message ?: "bootstrap assets are missing")
        }
        val missing = FILES.filter { assets[it]?.isNotEmpty() != true }
        if (missing.isNotEmpty()) {
            return BootstrapPlan.Failed(version, "missing assets: ${missing.joinToString()}")
        }
        val body = runCatching { buildMessage(version, assets) }.getOrElse { error ->
            return BootstrapPlan.Failed(version, error.message ?: "could not pack the bundle")
        }
        return if (body.byteSize > MAX_MESSAGE_BYTES) {
            BootstrapPlan.TooLarge(version, body.byteSize, MAX_MESSAGE_BYTES)
        } else {
            BootstrapPlan.Ready(version, body, FILES)
        }
    }

    private fun read(context: Context, name: String): String =
        context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }

    private fun buildMessage(version: String, assets: Map<String, ByteArray>): MessageBody {
        val archive = gzip(tar(assets))
        val encoded = Base64.encodeToString(archive, Base64.NO_WRAP)
        val text = buildString {
            appendLine("Install the Hermes job bundle from this app on the connected server.")
            appendLine()
            appendLine("The tar.gz below is base64-encoded. Save the characters between the BEGIN/END")
            appendLine("markers (without the marker lines) to /tmp/hermes-bootstrap.b64, then run this")
            appendLine("one line:")
            appendLine()
            appendLine(
                "mkdir -p /tmp/hermes-bootstrap && base64 -d < /tmp/hermes-bootstrap.b64 | " +
                    "tar -xz -C /tmp/hermes-bootstrap && " +
                    "sh /tmp/hermes-bootstrap/bootstrap/install.sh",
            )
            appendLine()
            appendLine("Read /tmp/hermes-bootstrap/bootstrap/INSTALL.md and follow it. Bundle version:")
            appendLine(version.ifBlank { "(unknown)" })
            appendLine()
            appendLine("---BEGIN HERMES BOOTSTRAP---")
            appendLine(encoded)
            append("---END HERMES BOOTSTRAP---")
        }
        return MessageBody(text)
    }

    /** Minimal ustar writer: regular files only, fixed mtime, no owner metadata. */
    private fun tar(assets: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for (name in FILES) {
            val bytes = assets.getValue(name)
            val header = ByteArray(512)
            put(header, 0, 100, "bootstrap/$name")
            put(header, 100, 8, if (name in EXECUTABLE) "0000755\u0000" else "0000644\u0000")
            put(header, 108, 8, "0000000\u0000")
            put(header, 116, 8, "0000000\u0000")
            put(header, 124, 12, "%011o\u0000".format(Locale.ROOT, bytes.size))
            put(header, 136, 12, "00000000000\u0000")
            for (i in 148 until 156) header[i] = ' '.code.toByte()
            header[156] = '0'.code.toByte()
            put(header, 257, 6, "ustar\u0000")
            put(header, 263, 2, "00")
            var checksum = 0
            for (byte in header) checksum += byte.toInt() and 0xff
            put(header, 148, 8, "%06o\u0000 ".format(Locale.ROOT, checksum))
            out.write(header)
            out.write(bytes)
            val pad = (512 - bytes.size % 512) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun put(target: ByteArray, offset: Int, length: Int, value: String) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        bytes.copyInto(target, offset, 0, minOf(bytes.size, length))
    }
}
