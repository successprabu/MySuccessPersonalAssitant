package com.mysuccessai.voice

import java.time.*
import java.util.Locale

enum class OfficeTask { INBOX, PRIORITY, INTERVIEWS, SUMMARY, FOLLOWUPS, AGENDA, CREATE, COMPOSE, GMAIL }

data class Meeting(val start: Long, val end: Long, val title: String, val allDay: Boolean)

object OfficeRules {
    const val GMAIL = "com.google.android.gm"
    fun task(s: String): OfficeTask? = when(s.lowercase(Locale.ROOT).trim()) {
        "read email","read emails","read my emails","read my email","read gmail","my emails","emails","inbox","மின்னஞ்சல்கள்","மின்னஞ்சல்களை படி" -> OfficeTask.INBOX
        "important emails","read important emails","முக்கிய மின்னஞ்சல்கள்" -> OfficeTask.PRIORITY
        "interviews","interview invitations","show interviews","நேர்காணல்கள்" -> OfficeTask.INTERVIEWS
        "email summary","mail summary","summarize my emails","மின்னஞ்சல் சுருக்கம்" -> OfficeTask.SUMMARY
        "pending follow ups","pending follow-ups","follow ups","follow-ups","தொடர்பு பட்டியல்" -> OfficeTask.FOLLOWUPS
        "today's meetings","meetings today","my meetings","today's agenda","calendar","daily meeting summary","what meetings do i have today","இன்றைய கூட்டங்கள்" -> OfficeTask.AGENDA
        "create event","create an event","add event","schedule meeting","schedule a meeting","கூட்டம் அமை" -> OfficeTask.CREATE
        "compose email","write an email","new email","மின்னஞ்சல் எழுது" -> OfficeTask.COMPOSE
        "open gmail","ஜிமெயில் திற" -> OfficeTask.GMAIL
        else -> null
    }
    fun interview(text: String) = Regex("""(?i)\b(interview(s|ing)?|hiring round|technical round|recruiter screen|candidate assessment)\b|நேர்காணல்""").containsMatchIn(text)
    fun priority(text: String) = interview(text) || MessageRules.important(text) ||
        Regex("""(?i)\b(action required|approval required|please respond|follow[ -]?up|time sensitive)\b""").containsMatchIn(text)
    // Strip complete dates only for classification. Keep security keywords and standalone codes.
    private val dates = Regex("""(?i)\b(?:(?:19|20)\d{2}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}[-/]\d{1,2}[-/](?:19|20)\d{2}|(?:\d{1,2} )?(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]* (?:\d{1,2},? )?(?:19|20)\d{2})\b""")
    fun sensitive(text: String) = MessageRules.sensitive(dates.replace(text,"date"))
    fun today(rows: List<Meeting>, date: LocalDate, zone: ZoneId): List<Meeting> {
        return rows.filter {
            val tz = if (it.allDay) ZoneOffset.UTC else zone
            val from = date.atStartOfDay(tz).toInstant().toEpochMilli()
            val until = date.plusDays(1).atStartOfDay(tz).toInstant().toEpochMilli()
            it.start < until && (it.end > from || it.start >= from)
        }.sortedWith(compareByDescending<Meeting> { it.allDay }.thenBy { it.start })
    }
}
