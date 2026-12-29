package com.mysuccessai.voice

import java.time.*
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class Proposal(val reason:String, val date:LocalDate?, val time:LocalTime?) {
    val due get() = date?.let { d -> time?.let { d.atTime(it) } }
}

object PlannerRules {
    private val day = Regex("""\b(today|tonight|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{4}-\d\d-\d\d|\d{1,2}/\d{1,2}/\d{4})\b""")
    private val clock = Regex("""\b(\d{1,2})(?::(\d\d))?\s*(am|pm)\b|\b(\d{1,2}):(\d\d)\b""")
    private val request = Regex("""\b(please|kindly|can you|could you|reply|respond|submit|send|share|pay|approve|review|action required|call me|follow[ -]?up|remind|confirm|deadline|due|urgent|asap)\b""")
    private val ignore = Regex("""\b(cancelled|canceled|completed|paid|no action|do not|don't|no need|not required|unsubscribe|verification|otp|password)\b""")
    fun detect(text:String, received:LocalDateTime):Proposal? {
        val s=text.take(3800).lowercase(Locale.ROOT)
        if (ignore.containsMatchIn(s) || !request.containsMatchIn(s)) return null
        val days=day.findAll(s).map { it.value }.distinct().toList()
        val times=clock.findAll(s).toList()
        val base=received.toLocalDate()
        val date=days.singleOrNull()?.let { value ->
            runCatching {
                when {
                    value=="today" || value=="tonight" -> base
                    value=="tomorrow" -> base.plusDays(1)
                    '/' in value -> value.split('/').map(String::toInt).let { LocalDate.of(it[2],it[1],it[0]) }
                    '-' in value -> LocalDate.parse(value)
                    else -> base.with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(value.uppercase(Locale.ROOT))))
                }
            }.getOrNull()
        }
        val time=times.singleOrNull()?.groupValues?.let { g ->
            runCatching {
                if (g[3].isEmpty()) LocalTime.of(g[4].toInt(),g[5].toInt())
                else {
                    val h=g[1].toInt()
                    require(h in 1..12)
                    LocalTime.of(h%12 + if(g[3]=="pm") 12 else 0,g[2].ifEmpty { "0" }.toInt())
                }
            }.getOrNull()
        }
        val reason=when {
            days.isNotEmpty() || times.isNotEmpty() || "due" in s || "deadline" in s -> "Possible deadline"
            "call me" in s -> "Call back"
            "urgent" in s || "asap" in s -> "Priority request"
            else -> "Follow up"
        }
        return Proposal(reason,date,time)
    }

    fun next(now:LocalDateTime, time:LocalTime, weekdays:Boolean, friday:Boolean=false):LocalDateTime {
        var at=now.toLocalDate().atTime(time)
        if (at<=now) at=at.plusDays(1)
        while ((weekdays && at.dayOfWeek.value>5) || (friday && at.dayOfWeek!=DayOfWeek.FRIDAY)) at=at.plusDays(1)
        return at
    }

    fun group(task:Memory, now:LocalDateTime):String = when {
        task.done -> "Completed"
        task.due==null -> "Unscheduled"
        task.due<now -> "Overdue"
        task.due.toLocalDate()==now.toLocalDate() -> "Today"
        task.due.toLocalDate()==now.toLocalDate().plusDays(1) -> "Tomorrow"
        else -> "Later"
    }
}
