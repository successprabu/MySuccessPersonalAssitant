package com.mysuccessai.voice

import java.time.*

fun main() {
    val now=LocalDateTime.of(2026,12,31,19,30)
    fun detect(body:String)=PlannerRules.detect(body,now)
    check(detect("Please send the quotation tomorrow by 5 pm")?.due==LocalDateTime.of(2027,1,1,17,0))
    check(detect("Review by Friday 12 AM")?.due==LocalDateTime.of(2027,1,1,0,0))
    check(detect("Payment due 12/01/2027 at 12:15 pm")?.due==LocalDateTime.of(2027,1,12,12,15))
    check(detect("Submit by 2027-02-29 17:30")?.due==null)
    check(detect("Submit tomorrow at 25:00")?.due==null)
    check(detect("Reply today or tomorrow at 10 am")?.due==null)
    check(detect("Review tomorrow 10 am or 11 am")?.due==null)
    check(detect("Please call me")?.reason=="Call back")
    check(detect("No action required, deadline cancelled")==null)
    check(detect("Please send OTP tomorrow")==null)
    check(detect("It's nice today")==null)
    val fri=now.plusDays(1)
    check(PlannerRules.next(fri,LocalTime.NOON,true)==fri.plusDays(3).with(LocalTime.NOON))
    check(PlannerRules.next(fri,LocalTime.NOON,false,true)==fri.plusWeeks(1).with(LocalTime.NOON))
    check(PlannerRules.next(now,now.toLocalTime(),false)==fri)
    val old=MemoryRules.decode("""[{"id":"1","kind":"TASK","text":"Review","done":false,"sent":"","due":"2026-12-31T18:00"}]""").single()
    check(old.completed==null && PlannerRules.group(old,now)=="Overdue")
    val completed=old.copy(done=true,completed=now)
    check(MemoryRules.decode(MemoryRules.encode(listOf(completed))).single()==completed)
    check(completed.alarm(now)==null)
    val repeating=old.copy(due=fri,repeat=Repeat.WEEKDAYS)
    check(repeating.toggle(fri).due==fri.plusDays(3))
    check(repeating.copy(repeat=Repeat.WEEKLY).toggle(fri.plusDays(9)).due==fri.plusWeeks(2))
    check(MemoryRules.decode(MemoryRules.encode(listOf(repeating))).single()==repeating)
    println("Planner checks passed")
}
