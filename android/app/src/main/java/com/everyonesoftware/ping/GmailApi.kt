package com.everyonesoftware.ping

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

internal class GmailMailbox(val account: String, val events: List<Event>)
internal class GmailAccessException : IOException("Gmail authorization was rejected")

/** Blocking read-only Gmail client. Call off the main thread. */
internal class GmailApi(private val open: (URL) -> HttpsURLConnection) {
    constructor() : this({ it.openConnection() as HttpsURLConnection })

    fun account(token: String): String = account(Session(token))

    fun load(token: String): GmailMailbox {
        val session = Session(token)
        return load(session, account(session))
    }

    /** The caller must verify this account with [account] using the same token before loading. */
    fun load(token: String, account: String): GmailMailbox {
        if (mailboxAddress(account) != account) throw IOException("Invalid Gmail account")
        return load(Session(token), account)
    }

    /**
     * Loads one message's plain text. As with [load], the caller must first verify that
     * [token] belongs to the mailbox that listed [id].
     */
    fun body(token: String, id: String): MessageBody {
        if (!messageId.matches(id)) throw IOException("Invalid Gmail message")
        val session = Session(token)
        val fields = "fields=id,payload"
        val message = session.get("messages/$id?format=full&$fields", maxBytes = MAX_BODY_BYTES)
        val payload = message?.takeIf { it.string("id") == id }?.optJSONObject("payload")
            ?: throw IOException("Invalid Gmail message response")
        return plainBody(payload) { attachment ->
            session.get("messages/$id/attachments/$attachment?fields=data", maxBytes = MAX_BODY_BYTES)
                ?.string("data") ?: throw IOException("Invalid Gmail message response")
        }
    }

    private fun account(session: Session): String =
        mailboxAddress(session.get("profile?fields=emailAddress")?.string("emailAddress").orEmpty())
            ?: throw IOException("Invalid Gmail profile response")

    private fun load(session: Session, account: String): GmailMailbox {
        val page = session.get("messages?labelIds=INBOX&maxResults=15&includeSpamTrash=false&fields=messages%28id%29")
        val messages = page?.optJSONArray("messages")
        val seen = mutableSetOf<String>()
        var failure: IOException? = null
        val events = buildList {
            for (index in 0 until minOf(messages?.length() ?: 0, MAX_MESSAGES)) {
                val id = messages?.optJSONObject(index)?.string("id") ?: continue
                if (!messageId.matches(id) || !seen.add(id)) continue
                val message = try {
                    session.get(
                        "messages/$id?format=full&fields=id,labelIds,internalDate,snippet,payload%28headers%28name,value%29%29",
                        skipNotFound = true
                    )?.also {
                        if (it.string("id") != id) throw IOException("Invalid Gmail message response")
                    }
                } catch (error: GmailAccessException) {
                    throw error
                } catch (error: IOException) {
                    // One bad message must not hide the others.
                    failure = error
                    null
                } ?: continue
                val labels = message.optJSONArray("labelIds") ?: continue
                if ((0 until labels.length()).none { labels.opt(it) == "INBOX" }) continue
                val time = message.string("internalDate")?.toLongOrNull()?.takeIf { it >= 0 } ?: continue
                val headers = message.optJSONObject("payload")?.optJSONArray("headers")
                var fromCount = 0
                var address = ""
                var subject: String? = null
                for (headerIndex in 0 until (headers?.length() ?: 0)) {
                    val header = headers?.optJSONObject(headerIndex) ?: continue
                    val headerName = header.string("name") ?: continue
                    val value = header.string("value").orEmpty()
                    if (headerName.equals("From", ignoreCase = true)) {
                        if (++fromCount == 1) address = senderAddress(value).orEmpty()
                    } else if (subject == null && headerName.equals("Subject", ignoreCase = true)) {
                        subject = previewText(value, 512).ifEmpty { null }
                    }
                }
                add(Event(EventKey(Source.EMAIL, account, id), if (fromCount == 1) address else "", time,
                    previewText(decodeSnippet(message.string("snippet").orEmpty()), 1_024), subject = subject))
            }
        }
        // With nothing to show, report the failure instead of an empty inbox.
        if (events.isEmpty()) failure?.let { throw it }
        return GmailMailbox(account, events)
    }

    private inner class Session(private val token: String) {
        private val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)

        init {
            if (token.length !in 1..4_096 || !bearerToken.matches(token)) {
                throw IOException("Invalid Gmail access token")
            }
        }

        private fun timeoutMillis(): Int {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) throw IOException("Gmail request timed out")
            return TimeUnit.NANOSECONDS.toMillis(remaining).coerceIn(1L, 5_000L).toInt()
        }

        fun get(path: String, skipNotFound: Boolean = false, maxBytes: Int = MAX_BYTES): JSONObject? {
            try {
                val timeout = timeoutMillis()
                val connection = open(URI.create("https://gmail.googleapis.com/gmail/v1/users/me/$path").toURL())
                try {
                    connection.requestMethod = "GET"
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.doOutput = false
                    connection.connectTimeout = timeout
                    connection.readTimeout = timeout
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Accept", "application/json")
                    when (connection.responseCode) {
                        200 -> Unit
                        401 -> throw GmailAccessException()
                        404 -> if (skipNotFound) return null else throw IOException()
                        else -> throw IOException()
                    }
                    val bytes = ByteArrayOutputStream()
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(8_192)
                        while (true) {
                            timeoutMillis()
                            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes + 1 - bytes.size()))
                            if (count < 0) break
                            if (count > maxBytes - bytes.size()) throw IOException()
                            bytes.write(buffer, 0, count)
                        }
                    }
                    timeoutMillis()
                    val json = JSONTokener(String(bytes.toByteArray(), Charsets.UTF_8))
                    val result = json.nextValue() as? JSONObject ?: throw JSONException("Expected a Gmail object")
                    if (json.nextClean() != '\u0000') throw JSONException("Expected one Gmail object")
                    return result
                } finally {
                    connection.disconnect()
                }
            } catch (error: GmailAccessException) {
                throw error
            } catch (_: IOException) {
                throw IOException("Gmail request failed")
            } catch (_: JSONException) {
                throw IOException("Invalid Gmail response")
            }
        }
    }

    private companion object {
        const val MAX_MESSAGES = 15
        const val MAX_BYTES = 128 * 1024
        const val MAX_BODY_BYTES = 2 * 1024 * 1024
        val messageId = Regex("[A-Za-z0-9_-]{1,128}")
        val bearerToken = Regex("[A-Za-z0-9._~+/.-]+={0,8}")
        val atom = "[A-Za-z0-9!#\u0024%&'*+/=?^_`{|}~-]+"
        val localPart = Regex("$atom(?:\\.$atom)*")
        val domainLabel = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
        val domain = Regex("$domainLabel(?:\\.$domainLabel)+")
        val quotedPhrase = Regex("\"(?:[^\"\\\\]|\\\\.)*\"")
        val snippetEntity = Regex("&(#(?:[0-9]+|[xX][0-9a-fA-F]+)|[A-Za-z][A-Za-z0-9]*);")
        val namedSnippetEntities = mapOf(
            "amp" to "&", "apos" to "'", "quot" to "\"", "lt" to "<", "gt" to ">",
            "nbsp" to "\u00a0", "hellip" to "…", "ndash" to "–", "mdash" to "—",
            "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”"
        )

        fun JSONObject.string(key: String): String? = opt(key) as? String

        fun mailboxAddress(value: String): String? {
            if (value.length !in 3..254) return null
            val local = value.substringBefore('@')
            val host = value.substringAfter('@', "")
            if (local.length > 64 || !localPart.matches(local) || !domain.matches(host)) return null
            // Preserve the local part (including plus tags); only DNS names are case-insensitive.
            return "$local@${host.lowercase()}"
        }

        fun senderAddress(value: String): String? {
            if (value.length > 1_024 || value.any { it.isISOControl() }) return null
            val from = value.trim()
            mailboxAddress(from)?.let { return it }
            val left = from.lastIndexOf('<')
            if (left < 0 || !from.endsWith('>')) return null
            val phrase = from.substring(0, left).trim()
            if (phrase.any { it in "()<>,;:@[]\\\"" } && !quotedPhrase.matches(phrase)) return null
            return mailboxAddress(from.substring(left + 1, from.lastIndex).trim())
        }

        // Decode references once without parsing tags or interpreting the decoded text as markup.
        fun decodeSnippet(text: String): String = snippetEntity.replace(text) { match ->
            val entity = match.groupValues[1]
            if (entity.startsWith('#')) {
                val codePoint = if (entity.startsWith("#x", ignoreCase = true)) {
                    entity.substring(2).toIntOrNull(16)
                } else {
                    entity.substring(1).toIntOrNull()
                }
                if (codePoint != null && Character.isValidCodePoint(codePoint) && codePoint !in 0xD800..0xDFFF) {
                    String(Character.toChars(codePoint))
                } else {
                    match.value
                }
            } else {
                namedSnippetEntities[entity] ?: match.value
            }
        }

        fun previewText(text: String, limit: Int): String = text.take(limit).map {
            if (it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069') ' ' else it
        }.joinToString("").trim()
    }
}
