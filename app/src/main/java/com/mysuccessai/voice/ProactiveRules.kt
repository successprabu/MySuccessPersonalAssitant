package com.mysuccessai.voice

import java.time.*

internal enum class Focus(val title:String) {
    CALLS("Repeated or frequent missed callers"),
    MESSAGES("Messages to review"),
    DATES("Birthdays and anniversaries"),
    WORK("Pending work and priority mail")
}

internal object ProactiveRules {
    fun daytime(now:LocalDateTime)=now.hour in 8..20
    fun next(now:LocalDateTime):LocalDateTime {
        val hour=now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        return when {
            hour.hour<8 -> hour.withHour(8)
            hour.hour>20 -> hour.plusDays(1).withHour(8)
            else -> hour
        }
    }
    fun callers(rows:List<CallAlert>,frequent:List<String>):List<String> =
        rows.filter { it.missed && it.name.isNotBlank() }.groupBy { it.name.trim().lowercase() }
            .values.filter { group -> group.size>=2 || frequent.any { it.equals(group.first().name,true) } }
            .sortedByDescending { it.size }.map { it.first().name }
    fun waiting(age:Long,important:Boolean,reviewed:Boolean,dismissed:Boolean)=
        !reviewed && !dismissed && age in (if(important) 900000L else 3600000L)..86400000L
    fun occasions(rows:List<Memory>,now:LocalDateTime)=rows.filter {
        it.kind.annual && it.next(now)?.toLocalDate()?.let { day ->
            day==now.toLocalDate() || day==now.toLocalDate().plusDays(1)
        }==true
    }.sortedBy { it.next(now) }
    fun work(rows:List<Memory>,now:LocalDateTime)=rows.filter {
        it.kind==Kind.TASK && !it.done && (it.followUp || it.due?.toLocalDate()?.let { d-> d<=now.toLocalDate() }==true)
    }.sortedBy { it.due ?: LocalDateTime.MAX }
    fun fresh(now:LocalDateTime,available:Set<Focus>,enabled:Set<Focus>,seen:Set<Focus>)=
        if(daytime(now)) available.intersect(enabled)-seen else emptySet()
}
