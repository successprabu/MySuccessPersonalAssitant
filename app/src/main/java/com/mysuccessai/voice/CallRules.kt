package com.mysuccessai.voice

import java.util.Calendar
import java.util.Locale

data class CallAlert(val time: Long, val name: String, val missed: Boolean)

enum class CallTask { SUMMARY, MISSED, ANSWER, DECLINE, BUSY, CALLBACK, REMIND, CONTACT, DASHBOARD }

object CallRules {
    private val missed = setOf("missed call","missed calls","missed voice call","தவறிய அழைப்பு","தவறவிட்ட அழைப்பு","தவறிய அழைப்புகள்")
    private val generic = missed + setOf("incoming call","incoming voice call","phone","உள்வரும் அழைப்பு","unknown","private number","unknown caller")
    private fun clean(s: String) = s.trim().lowercase(Locale.ROOT)
    fun missedLabel(s: String) = clean(s) in missed || clean(s).matches(Regex("[0-9]+ missed calls?"))
    fun caller(title: String, text: String): String {
        val first = title.trim()
        val fallback = text.trim()
        val value = if (first.isBlank() || clean(first) in generic || missedLabel(first)) fallback else first
        if (clean(value) in generic || missedLabel(value) || value.length > 80 || value.contains('\n')) return ""
        return value.replace(Regex("[\\p{Cc}\\p{Cf}]"),"").trim()
    }
    fun phone(name: String): String? = name.replace(Regex("[ ()-]"),"").takeIf {
        it.matches(Regex("[+]?\\d{3,15}"))
    }
    fun button(label: String): CallTask? = when (clean(label)) {
        "answer","accept","answer call","பதிலளி","ஏற்கவும்","ஏற்க" -> CallTask.ANSWER
        "decline","reject","decline call","நிராகரி","நிராகரிக்கவும்" -> CallTask.DECLINE
        else -> null
    }
    fun task(s: String): CallTask? = when (clean(s)) {
        "call summary","daily call summary","today's calls","who called me today","இன்றைய அழைப்புகள்" -> CallTask.SUMMARY
        "missed calls","show missed calls","my missed calls","who did i miss","தவறிய அழைப்புகள்" -> CallTask.MISSED
        "answer","answer call","answer the call","accept call","காலை எடு","அழைப்பை ஏற்கவும்" -> CallTask.ANSWER
        "reject call","decline call","decline the call","reject the call","அழைப்பை நிராகரி" -> CallTask.DECLINE
        "busy reply","busy mode","i am busy","i'm busy","பிஸி மோடு" -> CallTask.BUSY
        "call back","call back last missed call","return my last missed call","திரும்ப அழை" -> CallTask.CALLBACK
        "remind me to call back","callback reminder","கால் பேக் ரிமைண்டர்" -> CallTask.REMIND
        "add contact","save contact","புதிய தொடர்பு" -> CallTask.CONTACT
        "calls","open calls","call management","அழைப்புகள்" -> CallTask.DASHBOARD
        else -> if (minutes(s) != null) CallTask.REMIND else null
    }
    fun minutes(s: String): Int? = Regex("remind me to call back (?:in|after) ([0-9]{1,3}) minutes?")
        .matchEntire(clean(s))?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..180 }
    fun today(rows: List<CallAlert>, now: Long): List<CallAlert> {
        val start = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY,0)
            set(Calendar.MINUTE,0)
            set(Calendar.SECOND,0)
            set(Calendar.MILLISECOND,0)
        }.timeInMillis
        return rows.filter { it.time in start..now }.sortedByDescending { it.time }
    }
}
