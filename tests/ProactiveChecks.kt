package com.mysuccessai.voice

import java.time.LocalDateTime

fun main() {
    val now=LocalDateTime.of(2026,12,31,10,15)
    check(ProactiveRules.next(now)==now.withHour(11).withMinute(0))
    check(ProactiveRules.next(now.withHour(2)).hour==8)
    check(ProactiveRules.next(now.withHour(20))==LocalDateTime.of(2027,1,1,8,0))
    val all=Focus.entries.toSet()
    check(ProactiveRules.fresh(now,all,setOf(Focus.WORK,Focus.DATES),setOf(Focus.WORK))==setOf(Focus.DATES))
    check(ProactiveRules.fresh(now.withHour(21),all,all,emptySet()).isEmpty())
    check(ProactiveRules.fresh(now,all,emptySet(),emptySet()).isEmpty())
    check(ProactiveRules.fresh(now,all,all,all).isEmpty())
    val rows=listOf(CallAlert(1,"Sam",true),CallAlert(2,"SAM",true),CallAlert(3,"Ann",true),CallAlert(4,"Bob",false))
    check(ProactiveRules.callers(rows,listOf("Ann","Bob"))==listOf("Sam","Ann"))
    check(!ProactiveRules.waiting(899999,true,false,false))
    check(ProactiveRules.waiting(900000,true,false,false))
    check(!ProactiveRules.waiting(900000,false,false,false))
    check(ProactiveRules.waiting(3600000,false,false,false))
    check(!ProactiveRules.waiting(3600000,false,true,false))
    check(!ProactiveRules.waiting(3600000,true,false,true))
    check(!ProactiveRules.waiting(86400001,true,false,false))
    val task=Memory("Report",Kind.TASK,now)
    val birthday=Memory("Birthday",Kind.BIRTHDAY,now.plusDays(1).minusYears(5))
    val anniversary=Memory("Anniversary",Kind.ANNIVERSARY,now.minusHours(1))
    val records=listOf(task,task.copy(done=true),task.copy(due=now.plusDays(1)),birthday,anniversary)
    check(ProactiveRules.work(records,now)==listOf(task))
    check(ProactiveRules.occasions(records,now)==listOf(anniversary,birthday))
    println("Phase 31 proactive secretary checks passed")
}
