package com.everyonesoftware.ping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TimelineTest {
    private val number = "+15550100001"
    private val email = "sample@example.invalid"
    private val cam = Person("cam", "Sample contact", setOf(Endpoint(Source.SMS, number), Endpoint(Source.EMAIL, email)))
    private fun event(source: Source, address: String, time: Long, account: String = "one", id: String = "1", direct: Boolean = true) =
        Event(EventKey(source, account, id), address, time, "Sample $time", direct = direct)

    @Test fun exactLinksUnifyEmailTextAndCallsChronologically() {
        val message = event(Source.EMAIL, email, 1)
        val text = event(Source.SMS, number, 2)
        val call = event(Source.CALL, number, 3)
        val thread = timeline(listOf(cam), listOf(call, message, text)).single()
        assertEquals("person:cam", thread.id)
        assertEquals(listOf(message, text, call), thread.events)
    }

    @Test fun duplicateProviderIdIsScopedBySourceAndAccount() {
        val mail = event(Source.EMAIL, email, 1)
        val anotherMailbox = event(Source.EMAIL, email, 2, account = "two")
        val sms = event(Source.SMS, number, 3)
        assertEquals(listOf(mail, anotherMailbox, sms), timeline(listOf(cam), listOf(sms, mail, anotherMailbox, mail)).single().events)
    }

    @Test fun ambiguousAndNonDirectEventsNeverJoinThePerson() {
        val duplicate = cam.copy(id = "other")
        val mail = event(Source.EMAIL, email, 1)
        val group = event(Source.EMAIL, email, 2, id = "group", direct = false)
        val result = timeline(listOf(cam, duplicate), listOf(mail, group))
        assertEquals(2, result.size)
        assertFalse(result.any { it.id.startsWith("person:") })
    }

    @Test fun unknownNumberDoesNotMixWithKnownContact() {
        val unknown = event(Source.SMS, "+15550109999", 4, id = "unknown")
        assertEquals(listOf("+15550109999", cam.name), timeline(listOf(cam), listOf(event(Source.SMS, number, 1), unknown)).map { it.name })
    }

    @Test fun scopedSearchUsesMatchingSourceAndPreservesFullConversation() {
        val mail = event(Source.EMAIL, email, 1).copy(subject = "Dinner")
        val text = event(Source.SMS, number, 2)
        val threads = timeline(listOf(cam), listOf(mail, text))
        val result = filterInbox(threads, Source.EMAIL, "dinner").single()
        assertEquals(mail, result.preview)
        assertEquals(listOf(mail, text), result.thread.events)
        assertEquals(emptyList<InboxResult>(), filterInbox(threads, Source.SMS, "dinner"))
    }

    @Test fun identicalPrivateCallerLabelsDoNotIdentifyTheSamePerson() {
        val first = event(Source.CALL, "Private number", 1, id = "first")
        val second = event(Source.CALL, "Private number", 2, id = "second")
        val threads = timeline(listOf(cam), listOf(first, second))
        assertEquals(listOf(listOf(second), listOf(first)), threads.map { it.events })
        assertEquals(2, threads.map { it.id }.toSet().size)
    }
}
