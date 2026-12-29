package com.mysuccessai.voice

import java.time.*
import java.util.Locale

enum class Desk { HOME, EMAIL, MEETINGS, NEXT, TOMORROW, DOCUMENTS, FOLLOW, BRIEF, WRITE }
data class Digest(val highlights:List<String>,val actions:List<String>) {
    fun render()=highlights.joinToString("\n\n")+
        if (actions.isEmpty()) "" else "\n\nPossible actions\n"+actions.joinToString("\n") { "• $it" }
}
data class MailPriority(val label:String,val order:Int,val due:LocalDateTime?)
object SecretaryRules {
    fun route(raw:String):Desk? = when(raw.trim().trimEnd('.','!','?').lowercase(Locale.ROOT)) {
        "secretary","open secretary","executive secretary","open executive secretary","என் செயலாளர்" -> Desk.HOME
        "executive briefing","brief me for work","work briefing","வேலை சுருக்கம்" -> Desk.BRIEF
        "prioritize my email","triage email","email triage","prioritize my emails","sort my emails","மின்னஞ்சல் முன்னுரிமை" -> Desk.EMAIL
        "meeting prep","prepare for meetings","prepare for my meetings","கூட்டத் தயாரிப்பு" -> Desk.MEETINGS
        "prepare my next meeting","prepare for my next meeting","next meeting brief","அடுத்த கூட்டம்" -> Desk.NEXT
        "prepare tomorrow's meetings","tomorrow meeting prep","நாளைய கூட்டங்கள்" -> Desk.TOMORROW
        "summarize document","summarize a document","document briefing","summarise document","ஆவண சுருக்கம்" -> Desk.DOCUMENTS
        "professional follow ups","professional follow-ups","review follow ups","review follow-ups","review followups","draft a follow up","draft a follow-up" -> Desk.FOLLOW
        "draft an email","draft a professional email","write a professional email" -> Desk.WRITE
        else -> null
    }
    val followRequest=Regex("""(?i)^(?:schedule a follow[- ]up (?:on|for)|follow up on)\s+(.+)$""")
    fun followTime(text:String,now:LocalDateTime):LocalDateTime? {
        val proposed=PlannerRules.detect("follow up "+text,now) ?: return null
        val day=proposed.date ?: return null
        val time=proposed.time ?: if (Regex("""\d|(?i)\b(noon|evening|morning|afternoon|night)\b""").containsMatchIn(text)) return null else LocalTime.of(9,0)
        return day.atTime(time).takeIf { it>now }
    }
    private val urgency=Regex("""(?i)\b(urgent|asap|immediately|overdue|emergency)\b|அவசர""")
    fun priority(text:String,received:LocalDateTime,now:LocalDateTime):MailPriority {
        val p=PlannerRules.detect(text,received)
        val urgent=urgency.containsMatchIn(text)
        return when {
            p?.date?.let { it<=now.toLocalDate() }==true -> MailPriority("Check deadline",0,p.due)
            urgent -> MailPriority("Urgent wording",0,p?.due)
            p!=null -> MailPriority(p.reason,1,p.due)
            OfficeRules.interview(text) -> MailPriority("Interview",2,null)
            OfficeRules.priority(text) -> MailPriority("Important",3,null)
            else -> MailPriority("For review",4,null)
        }
    }
    private val action=Regex("""(?i)\b(please|kindly|confirm|deliver|deadline|due|owner|must|next steps?|action items?|follow[ -]?up|send|review|approve|submit|responsible)\b|அனுப்ப|வேண்டும்|கடைசி தேதி""")
    private val key=Regex("""(?i)\b(decision|agreed|budget|cost|total|risk|schedule|approved|milestone|objective|conclusion)\b|\d+[%]|₹""")
    fun digest(text:String):Digest {
        val lines=text.splitToSequence(Regex("""[\r\n]+|(?<=[.!?])\s+""")).map { it.trim().take(320) }
            .filter { it.isNotBlank() }.distinct().take(2500).toList()
        val picks=lines.indices.sortedByDescending { i ->
            (if (i==0) 3 else 0)+(if (key.containsMatchIn(lines[i])) 4 else 0)+
                (if (action.containsMatchIn(lines[i])) 2 else 0)
        }.take(4).sorted().map { lines[it] }
        return Digest(picks,lines.filter { action.containsMatchIn(it) }.take(6))
    }
    fun upcoming(rows:List<Meeting>,now:Long)=rows.filter { !it.allDay && it.end>now }.sortedBy { it.start }
    fun conflicts(item:Meeting,rows:List<Meeting>)=rows.filter {
        it!==item && !it.allDay && !item.allDay && it.start<item.end && it.end>item.start
    }
    private val prefix=Regex("""(?i)^(?:(?:re|fw|fwd)\s*:\s*)+""")
    fun topic(s:String)=s.trim().replace(prefix,"").replace(Regex("""\s+""")," ").take(150)
    fun related(label:String,text:String):Boolean {
        val words=Regex("""[\p{L}\p{M}\p{N}]{3,}""")
        fun tokens(s:String)=words.findAll(s.lowercase(Locale.ROOT)).map { it.value }.filterNot {
            it in setOf("the","for","and","meeting","with","update","review","weekly","daily","follow","mail","email","team","project","call","status","sync","about","from")
        }.toSet()
        return tokens(label).intersect(tokens(text)).isNotEmpty()
    }
    fun draft(topic:String,style:Int):String {
        val subject=topic(topic).ifBlank { "our discussion" }
        val body=when(style) {
            0 -> "Thank you for your message regarding $subject. Could you please confirm the next steps and any deadlines I should keep in mind?"
            1 -> "I’m following up on $subject. Could you please share the current status and the expected completion date? Please let me know if you need anything from me."
            2 -> "For our discussion on $subject, I suggest we review progress, resolve open questions and agree on owners and deadlines. Is there anything else you would like to cover?"
            else -> "I’m writing regarding $subject. Could you please share the relevant details and let me know how we should proceed?"
        }
        return "Hello,\n\n$body\n\nThank you."
    }
}
