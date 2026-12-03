package com.everyonesoftware.ping

enum class Source(val label: String) { EMAIL("Email"), SMS("Text"), CALL("Call"), WHATSAPP("WhatsApp") }
data class Endpoint(val source: Source, val address: String)
data class Person(val id: String, val name: String, val endpoints: Set<Endpoint>)
data class EventKey(val source: Source, val account: String, val originalId: String) {
    val stableId: String get() = key(source.name, account, originalId)
}
data class Event(val key: EventKey, val address: String, val time: Long, val text: String,
                 val outgoing: Boolean = false, val subject: String? = null, val direct: Boolean = true)
data class Thread(val id: String, val name: String, val events: List<Event>)
data class InboxResult(val thread: Thread, val preview: Event)

fun filterInbox(threads: List<Thread>, source: Source?, query: String): List<InboxResult> {
    val term = query.trim()
    return threads.mapNotNull { thread ->
        val matchesName = thread.name.contains(term, ignoreCase = true)
        val preview = thread.events.lastOrNull { event ->
            (source == null || event.key.source == source) &&
                (matchesName || event.text.contains(term, ignoreCase = true) ||
                    event.subject?.contains(term, ignoreCase = true) == true)
        } ?: return@mapNotNull null
        InboxResult(thread, preview)
    }.sortedWith(compareByDescending<InboxResult> { it.preview.time }.thenBy { it.thread.id })
}

private val internationalNumber = Regex("\\+[1-9][0-9]{1,14}")

// Adapters supply validated E.164 numbers. Never guess a country code or merge on a name.
private fun Endpoint.identity(): Endpoint? = when (source) {
    Source.EMAIL -> takeIf { address.isNotBlank() }
    else -> if (internationalNumber.matches(address)) Endpoint(Source.SMS, address) else null
}

private fun key(vararg parts: String) = parts.joinToString("") { "${it.length}:$it" }

fun timeline(people: List<Person>, events: List<Event>): List<Thread> {
    val owners = people.flatMap { person -> person.endpoints.mapNotNull { it.identity()?.let { address -> address to person } } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, matches) -> matches.distinctBy(Person::id).singleOrNull() }
    return events.distinctBy(Event::key).groupBy { event ->
        val identity = Endpoint(event.key.source, event.address).identity()
        val person = if (event.direct) owners[identity] else null
        when {
            person != null -> "person:${person.id}" to person.name
            !event.direct || identity == null ->
                "unlinked:${key("isolated", event.key.source.name, event.key.account, event.key.originalId)}" to
                    if (event.direct) event.address.ifBlank { "Unknown sender" }
                    else event.subject.orEmpty().ifBlank { "Group conversation" }
            else -> "unlinked:${key("address", event.key.source.name, event.key.account, event.address)}" to event.address
        }
    }.map { (identity, items) ->
        Thread(identity.first, identity.second, items.sortedWith(compareBy<Event> { it.time }
            .thenBy { it.key.source.name }.thenBy { it.key.account }.thenBy { it.key.originalId }))
    }.sortedWith(compareByDescending<Thread> { it.events.last().time }.thenBy { it.id })
}
