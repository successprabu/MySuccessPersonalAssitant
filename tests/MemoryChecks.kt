package com.mysuccessai.voice

import java.time.LocalDateTime
import org.json.JSONObject

fun main() {
    val now = LocalDateTime.of(2026,12,29,10,30)
    fun capture(s: String) = requireNotNull(MemoryRules.capture(s,now))
    val son = capture("Hey Success, remember that Alex Jones is my son.")
    check(son.kind == Kind.FAMILY && son.text == "Alex Jones is my son")
    check(capture("Remember that I prefer Tamil").kind == Kind.PREFERENCE)
    check(capture("Remember that Priya is my manager").kind == Kind.WORK)
    check(capture("Remember that Sara is a customer").kind == Kind.CUSTOMER)
    check(capture("என் மகன் அருண் நினைவில் வைத்துக்கொள்").kind == Kind.FAMILY)
    check(MemoryRules.capture("do not remember this",now)==null)
    check(MemoryRules.capture("call my son",now)==null)
    val later = capture("Remind me to send a quote in 15 minutes")
    check(later.due == now.plusMinutes(15) && later.text == "send a quote")
    check(capture("Remind me to read at 12 PM").due == now.withHour(12).withMinute(0))
    check(capture("Remind me to test tomorrow at 12:05 AM").due == now.plusDays(1).withHour(0).withMinute(5))
    check(capture("Remind me to call at 8 AM").due == now.plusDays(1).withHour(8).withMinute(0))
    check(capture("Remind me to work at 18 PM").due == null)
    check(later.copy(done=true).alarm(now) == null)
    check(later.copy(notified=later.due).alarm(now) == null)
    val birthday = Memory("Alex",Kind.BIRTHDAY,LocalDateTime.of(2020,2,29,9,0))
    check(birthday.next(now) == LocalDateTime.of(2027,2,28,9,0))
    val last = requireNotNull(birthday.next(now))
    check(birthday.copy(notified=last).alarm(last) == LocalDateTime.of(2028,2,29,9,0))
    val rows = listOf(later,son,birthday,Memory("Sample private data"),Memory("old son note",done=true))
    check(MemoryRules.decode(MemoryRules.encode(rows))==rows)
    check(MemoryRules.search("What is my son's name?",rows)==listOf(son))
    check(MemoryRules.search("என் மகனின் பெயர் என்ன",rows)==listOf(son))
    check(MemoryRules.search("When is Alex's birthday?",rows).first()==birthday)
    check(MemoryRules.search("What is my car?",rows).isEmpty())
    check(MemoryRules.search("my",rows).isEmpty())
    val query = "Who is my son?"
    val selected = MemoryRules.search(query,rows).map { it.description(now) }
    val payload = MemoryRules.payload("test",query,selected,false)
    val messages = JSONObject(payload).getJSONArray("messages")
    check(messages.length()==2 && messages.getJSONObject(1).getString("content").contains("Alex Jones"))
    check("private data" !in payload && "send a quote" !in payload && "tools" !in payload)
    check(runCatching { MemoryRules.payload("test",query,emptyList(),false) }.isFailure)
    println("Memory capture, retrieval, Tamil aliases, reminders, leap years, storage round trip and AI isolation passed")
}
