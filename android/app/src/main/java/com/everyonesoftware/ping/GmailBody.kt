package com.everyonesoftware.ping

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Base64
import org.json.JSONObject

internal sealed interface MessageBody {
    data object Loading : MessageBody
    data class Plain(val text: String, val truncated: Boolean = false) : MessageBody
    data object NoPlainText : MessageBody
    data class Failed(val reason: String) : MessageBody
}

internal class OpenMessage(val key: EventKey, val body: MessageBody)

private const val MAX_CHARS = 100_000
private const val MAX_DEPTH = 10
private val attachmentId = Regex("[A-Za-z0-9_-]{1,2048}")
private val charsetParameter = Regex("charset\\s*=\\s*\"?([A-Za-z0-9._:+-]+)", RegexOption.IGNORE_CASE)

/**
 * Joins the inline text/plain parts of a Gmail payload. HTML and attached files are never read.
 * [fetch] returns the data of a body that Gmail stores apart from its message.
 */
internal fun plainBody(payload: JSONObject, fetch: (String) -> String): MessageBody {
    val text = StringBuilder()
    var truncated = false
    fun visit(part: JSONObject, depth: Int) {
        if (truncated || depth > MAX_DEPTH || part.optString("filename").isNotEmpty()) return
        if (part.header("Content-Disposition").trim().startsWith("attachment", ignoreCase = true)) return
        val type = part.optString("mimeType").lowercase()
        if (type.startsWith("multipart/")) {
            val parts = part.optJSONArray("parts") ?: return
            for (index in 0 until parts.length()) visit(parts.optJSONObject(index) ?: continue, depth + 1)
        } else if (type == "text/plain") {
            val body = part.optJSONObject("body") ?: return
            var data = body.optString("data")
            if (data.isEmpty()) {
                val id = body.optString("attachmentId")
                if (id.isEmpty()) return
                if (!attachmentId.matches(id)) throw IOException("Invalid Gmail message response")
                data = fetch(id)
            }
            val decoded = readable(decode(data, part.header("Content-Type")))
            if (decoded.isEmpty()) return
            if (text.isNotEmpty()) text.append("\n\n")
            text.append(decoded)
            if (text.length > MAX_CHARS) {
                truncated = true
                val end = if (text[MAX_CHARS - 1].isHighSurrogate()) MAX_CHARS - 1 else MAX_CHARS
                text.setLength(end)
            }
        }
    }
    visit(payload, 0)
    return if (text.isEmpty()) MessageBody.NoPlainText else MessageBody.Plain(text.toString(), truncated)
}

private fun JSONObject.header(name: String): String {
    val headers = optJSONArray("headers") ?: return ""
    for (index in 0 until headers.length()) {
        val header = headers.optJSONObject(index) ?: continue
        if (header.optString("name").equals(name, ignoreCase = true)) return header.optString("value")
    }
    return ""
}

private fun decode(data: String, contentType: String): String {
    val bytes = try {
        Base64.getUrlDecoder().decode(data)
    } catch (_: IllegalArgumentException) {
        throw IOException("Invalid Gmail message response")
    }
    val declared = charsetParameter.find(contentType)?.groupValues?.get(1)?.let {
        try {
            Charset.forName(it)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    // ISO-2022 text is also valid UTF-8, so only its declared charset can read it.
    if (declared != null && declared.name().startsWith("ISO-2022")) return String(bytes, declared)
    // Prefer UTF-8 when the bytes are valid UTF-8, whatever the header claims.
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        String(bytes, declared ?: Charsets.UTF_8)
    }
}

/** Keeps line breaks and tabs; drops other control and direction-override characters. */
private fun readable(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n').map {
    val unsafe = it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069'
    if (unsafe && it != '\n' && it != '\t') ' ' else it
}.joinToString("").trim()
