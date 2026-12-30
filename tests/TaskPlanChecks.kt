package com.mysuccessai.voice

import java.time.LocalDateTime

fun main() {
    val now=LocalDateTime.of(2026,12,30,17,15)
    fun parse(s:String)=TaskPlan.parse(s,now)
    check(TaskPlan.candidate("Hey Success, "+TaskPlan.example))
    val steps=checkNotNull(parse("Hey Success, "+TaskPlan.example))
    check(steps.map { it.source }==listOf(PlanSource.CALLS,PlanSource.WHATSAPP,PlanSource.MAIL,PlanSource.REMINDER))
    check(steps[1].important)
    val task=steps.last().task!!
    check(task.text=="call Mercy" && task.due==now.toLocalDate().atTime(20,0))
    check(TaskPlan.duplicate(task,listOf(task.copy(id="saved"))))
    check(!TaskPlan.duplicate(task.copy(text="call someone else"),listOf(task)))
    check(parse("read SMS then check my pending tasks")?.size==2)
    check(parse("check missed calls read important WhatsApp messages prepare a summary of my emails and remind me to call Mercy at 8pm")?.size==4)
    check(parse("read emails and remind me to call Alex in 10 minutes")?.last()?.task?.due==now.plusMinutes(10))
    check(parse("read emails then remind me to call Alex at 8 am")?.last()?.task?.due==now.toLocalDate().plusDays(1).atTime(8,0))
    for(s in listOf("read WhatsApp messages","open WhatsApp and call Mercy","remind me to buy bread and milk","run workflow morning","open camera then open contacts"))
        check(!TaskPlan.candidate(s)) { s }
    for(s in listOf("read emails and call Mercy","check missed calls then delete messages",
        "check missed calls and do not read emails","check missed calls and remind me to call Alex",
        "read emails and read emails","read SMS then remind me to call Alex today at 1 pm",
        "read emails then remind me to pay Bob at 5 pm","read emails and read SMS and send a message",
        (1..9).joinToString(" then ") { "remind me to walk in $it minutes" }))
        check(parse(s)==null) { s }
    check("1 more" in TaskPlan.digest(listOf("a","b","c","d"),"none"))
    println("Phase 30 multi-step plan checks passed")
}
