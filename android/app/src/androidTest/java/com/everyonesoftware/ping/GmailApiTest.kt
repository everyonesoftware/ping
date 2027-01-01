package com.everyonesoftware.ping

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URL
import java.security.cert.Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Test

class GmailApiTest {
    @Test fun getsOneInboxPageAndOnlyRequestsPreviewFields() {
        val ids = (1..17).joinToString(",") { """{"id":"m$it"}""" }
        val fixture = Fixture(200 to profile, 200 to """{"messages":[$ids],"nextPageToken":"unused"}""",
            *(1..15).map { 200 to message("m$it") }.toTypedArray())

        val mailbox = fixture.api.load(token)

        assertEquals("me@example.test", mailbox.account)
        assertEquals((1..15).map { EventKey(Source.EMAIL, mailbox.account, "m$it") }, mailbox.events.map { it.key })
        assertEquals(Event(mailbox.events.first().key, "Sender@example.test", 1700000000123L,
            "Preview & text", subject = "Status"), mailbox.events.first())
        assertEquals(17, fixture.requests.size)
        assertEquals("/gmail/v1/users/me/profile?fields=emailAddress", fixture.requests[0].url.file)
        val listUrl = fixture.requests[1].url
        assertEquals("/gmail/v1/users/me/messages", listUrl.path)
        assertEquals(setOf("labelIds=INBOX", "maxResults=15", "includeSpamTrash=false", "fields=messages(id)"),
            listUrl.toURI().query.split('&').toSet())
        fixture.requests.drop(2).forEachIndexed { index, request ->
            assertEquals("/gmail/v1/users/me/messages/m${index + 1}", request.url.path)
            assertEquals(setOf("format=full", "fields=id,labelIds,internalDate,snippet,payload(headers(name,value))"),
                request.url.toURI().query.split('&').toSet())
        }
    }

    @Test fun decodesOnlyTheSnippetAsPlainTextInOnePass() {
        val fixture = Fixture(200 to profile, 200 to """{"messages":[{"id":"m1"}]}""",
            200 to message("m1", snippet = "It&#39;s &lt;tag&gt; &amp;#39; A&#x202e;B &#x1F44B; &unknown;",
                subject = "Status &#39;"))

        val event = fixture.api.load(token).events.single()

        assertEquals("It's <tag> &#39; A B 👋 &unknown;", event.text)
        assertEquals("Status &#39;", event.subject)
    }

    @Test fun skipsDeletedMovedAndUnsafeIdsWithoutFusingUnknownSenders() {
        val fixture = Fixture(200 to profile, 200 to """{"messages":[{"id":"gone"},{"id":"../profile"},
            {"id":"moved"},{"id":"m1"},{"id":"m1"},{"id":"m2"},{"id":"m3"}]}""",
            404 to "ignored", 200 to message("moved", label = "SENT"),
            200 to message("m1", "Name <first@example.test>, Other <second@example.test>"),
            200 to message("m2", "Name"), 200 to message("m3", "Name <valid@example.test>", duplicate = true))

        val account = fixture.api.account(token)
        assertEquals("me@example.test", account)
        assertEquals(1, fixture.requests.size)
        val events = fixture.api.load(token, account).events
        assertEquals(listOf("m1", "m2", "m3"), events.map { it.key.originalId })
        assertTrue(events.all { it.key.account == account })
        assertTrue(events.all { it.address.isEmpty() && it.direct })
        assertEquals(listOf("Unknown sender", "Unknown sender", "Unknown sender"), timeline(emptyList(), events).map { it.name })
        assertEquals(7, fixture.requests.size)
        assertFalse(fixture.requests[2].bodyRead)
    }

    @Test fun badStatusAndOversizedOrMalformedResponseDoNotExposeData() {
        val cases = listOf(401 to token, 302 to token, 200 to "[$token", 200 to "x".repeat(128 * 1024 + 1))
        for ((status, body) in cases) {
            val fixture = Fixture(status to body)
            val error = assertThrows(IOException::class.java) { fixture.api.load(token) }
            assertEquals(status == 401, error is GmailAccessException)
            assertFalse(error.toString().contains(token))
            assertNull(error.cause)
            assertEquals(1, fixture.requests.size)
            assertEquals(status == 200, fixture.requests.single().bodyRead)
        }
    }

    @Test fun keepsTheEmailsThatLoadWhenOthersFail() {
        val bad = listOf(500 to "ignored", 200 to "[", 200 to "x".repeat(128 * 1024 + 1),
            200 to message("other"))
        for (response in bad) {
            val fixture = Fixture(200 to profile,
                200 to """{"messages":[{"id":"m1"},{"id":"m2"},{"id":"m3"}]}""",
                200 to message("m1"), response, 200 to message("m3"))

            val events = fixture.api.load(token).events

            assertEquals(listOf("m1", "m3"), events.map { it.key.originalId })
        }
    }

    @Test fun failsWhenNothingLoadsOrAuthorizationIsRejected() {
        val list = 200 to """{"messages":[{"id":"m1"},{"id":"m2"}]}"""
        val nothing = Fixture(200 to profile, list, 500 to "ignored", 500 to "ignored")
        assertThrows(IOException::class.java) { nothing.api.load(token) }

        val rejected = Fixture(200 to profile, list, 200 to message("m1"), 401 to "ignored")
        assertThrows(GmailAccessException::class.java) { rejected.api.load(token) }
    }

    @Test fun readsOnlyInlinePlainTextFromTheWholePayload() {
        val html = part("text/html", "<b>html</b>")
        val file = part("text/plain", "attached file", extra = ""","filename":"notes.txt"""")
        val disposed = part("text/plain", "unnamed file",
            extra = ""","headers":[{"name":"Content-Disposition","value":"attachment"}]""")
        val inner = multipart("alternative", part("text/plain", "First\r\nline\u202e!"), html)
        val fixture = Fixture(200 to full("m1", multipart("mixed", inner, file, disposed,
            part("text/plain", "Footer"))))

        assertEquals(MessageBody.Plain("First\nline !\n\nFooter"), fixture.api.body(token, "m1"))

        val url = fixture.requests.single().url
        assertEquals("/gmail/v1/users/me/messages/m1", url.path)
        assertEquals("format=full&fields=id,payload", url.query)
    }

    @Test fun fetchesPlainTextThatGmailStoresSeparately() {
        val large = "x".repeat(200_000)
        val fixture = Fixture(
            200 to full("m1", """{"mimeType":"text/plain","body":{"attachmentId":"part_1"}}"""),
            200 to """{"data":"${encode(large.toByteArray())}"}""",
        )

        assertEquals(MessageBody.Plain("x".repeat(100_000), truncated = true), fixture.api.body(token, "m1"))
        assertEquals("/gmail/v1/users/me/messages/m1/attachments/part_1", fixture.requests[1].url.path)
    }

    @Test fun usesTheDeclaredCharsetOnlyWhenTheBytesAreNotUtf8() {
        val latin = ""","headers":[{"name":"Content-Type","value":"text/plain; charset=\"iso-8859-1\""}]"""
        for (bytes in listOf("café".toByteArray(Charsets.ISO_8859_1), "café".toByteArray())) {
            val payload = """{"mimeType":"text/plain","body":{"data":"${encode(bytes)}"}$latin}"""
            val fixture = Fixture(200 to full("m1", payload))

            assertEquals(MessageBody.Plain("café"), fixture.api.body(token, "m1"))
        }
    }

    @Test fun reportsHtmlOnlyMailAndRejectsBadBodyResponses() {
        val html = Fixture(200 to full("m1", part("text/html", "<p>Hello</p>")))
        assertEquals(MessageBody.NoPlainText, html.api.body(token, "m1"))

        val bad = listOf(full("other", part("text/plain", "Wrong message")), full("m1", "null"),
            full("m1", """{"mimeType":"text/plain","body":{"data":"***"}}"""),
            full("m1", """{"mimeType":"text/plain","body":{"attachmentId":"../profile"}}"""))
        for (response in bad) {
            val fixture = Fixture(200 to response)
            assertThrows(IOException::class.java) { fixture.api.body(token, "m1") }
            assertEquals(1, fixture.requests.size)
        }
    }

    internal class Fixture(vararg responses: Pair<Int, String>) {
        val requests = mutableListOf<Response>()
        val api = GmailApi { url ->
            val (status, body) = responses[requests.size]
            Response(url, status, body).also(requests::add)
        }
    }

    internal class Response(url: URL, private val status: Int, private val body: String) : HttpsURLConnection(url) {
        var bodyRead = false
            private set

        override fun getResponseCode(): Int {
            assertEquals("https", url.protocol)
            assertEquals("gmail.googleapis.com", url.host)
            assertEquals("GET", requestMethod)
            assertEquals("Bearer $token", getRequestProperty("Authorization"))
            assertFalse(url.toString().contains(token))
            assertFalse(instanceFollowRedirects)
            assertFalse(useCaches)
            assertFalse(doOutput)
            assertTrue(connectTimeout in 1..10000)
            assertTrue(readTimeout in 1..10000)
            return status
        }

        override fun getInputStream(): ByteArrayInputStream {
            bodyRead = true
            return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        }

        override fun getErrorStream() = error("Error response bodies must not be read")
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getCipherSuite() = "fixture"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate>? = null
    }

    companion object {
        private const val token = "fixture-private-token"
        private const val profile = """{"emailAddress":"me@EXAMPLE.TEST"}"""

        private fun encode(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun part(type: String, text: String, extra: String = ""): String {
            val data = encode(text.toByteArray())
            return """{"mimeType":"$type","body":{"data":"$data"}$extra}"""
        }

        private fun multipart(type: String, vararg parts: String) =
            """{"mimeType":"multipart/$type","parts":[${parts.joinToString(",")}]}"""

        private fun full(id: String, payload: String) = """{"id":"$id","payload":$payload}"""

        private fun message(id: String, from: String = "Sender Name <Sender@EXAMPLE.TEST>",
                            label: String = "INBOX", duplicate: Boolean = false,
                            snippet: String = "Preview & text", subject: String = "Status"): String {
            val moreHeaders = if (duplicate) """,{"name":"From","value":"other@example.test"}""" else ""
            return """{"id":"$id","labelIds":["$label"],"internalDate":"1700000000123",
                "snippet":"$snippet","payload":{"headers":[{"name":"fRoM","value":"$from"},
                {"name":"Subject","value":"$subject"}$moreHeaders]}}"""
        }
    }
}
