package com.mysuccessai.voice

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class PlanSource(val title:String) {
    CALLS("Missed calls today"), WHATSAPP("WhatsApp"), SMS("SMS"), MAIL("Email summary"),
    TASKS("Pending tasks"), REMINDER("Reminder")
}

internal data class PlanItem(val source:PlanSource,val important:Boolean=false,val task:Memory?=null) {
    val label get()=if(task==null) (if(important) "Important " else "")+source.title
        else "Remind me to "+task.text+" · "+task.due!!.format(DateTimeFormatter.ofPattern("dd MMM yyyy, h:mm a",Locale.ENGLISH))
}

internal object TaskPlan {
    const val example="Check my missed calls, read important WhatsApp messages, prepare a summary of my emails and remind me to call Mercy at 8 PM"
    private val lead=Regex("""(?i)^(?:hey success[, ]+)?(?:please |can you |could you )?(?:please )?""")
    private val first=Regex("""(?i)^(?:(?:check|read|list|show|review|summari[sz]e|prepare|give|tell|remind)\s|(?:my |important )?(?:missed calls|whats ?app messages|emails|pending tasks)\b)""")
    private val split=Regex("""(?i)(?:\s*[,;\n]+\s*(?:(?:and then|and|then)\s+)?|\s+(?:and then|then|and)\s+|\s+(?=(?:check|read|list|show|review|summari[sz]e|prepare|remind me)\s))""")
    private val topic=Regex("""(?i)\b(?:missed calls?|whats ?app messages?|sms|text messages?|emails?|e-mails?|mail|pending tasks?|remind me)\b""")
    private val action=Regex("""(?i)^(?:(?:check|read|list|show|review|summari[sz]e|prepare|give|tell)(?: me)? )?(?:(?:a |an )?(?:brief )?summary of )?(?:all )?(?:my )?(?:today's )?""")
    private val prohibited=Regex("""(?i)\b(?:no|not|never|don['’]?t|cancel|stop|instead|unless|if|except|ignore|skip)\b""")
    private fun clean(raw:String)=raw.trim().replaceFirst(lead,"").trimEnd('.','?','!').replace(Regex("[ \t]+")," ")
    fun candidate(raw:String):Boolean {
        val text=clean(raw)
        return first.containsMatchIn(text) && topic.containsMatchIn(text) && split.containsMatchIn(text) &&
            !(text.startsWith("remind me ",true) && topic.findAll(text).count()==1)
    }
    fun parse(raw:String,now:LocalDateTime):List<PlanItem>? {
        if(raw.length !in 5..700 || prohibited.containsMatchIn(raw)) return null
        val parts=clean(raw).split(split)
        if(parts.size !in 2..8) return null
        val steps=parts.map { part ->
            val line=part.trim().removePrefix("please ")
            if(line.startsWith("remind me to ",true)) {
                val normalized=line.replace(Regex("""(?i)(\d)([ap])\.?m\.?$"""),"$1 $2m")
                val task=MemoryRules.capture(normalized,now) ?: return null
                if(task.kind!=Kind.TASK || task.due==null || task.due<=now || task.text.length !in 2..140 ||
                    MessageRules.sensitive(task.text) || task.text.contains(Regex("""(?i)\b(?:remind me|send|delete|pay|transfer|password)\b"""))) return null
                PlanItem(PlanSource.REMINDER,task=task)
            } else {
                val words=line.lowercase(Locale.ROOT).replaceFirst(action,"").removeSuffix(" today")
                val important=words.startsWith("important ")
                val source=when(words.removePrefix("important ").removePrefix("my ")) {
                    "missed calls","missed call alerts" -> PlanSource.CALLS
                    "whatsapp","whats app","whatsapp messages","whats app messages" -> PlanSource.WHATSAPP
                    "sms","text messages","sms messages" -> PlanSource.SMS
                    "email","emails","mail","e-mails","gmail","email summary" -> PlanSource.MAIL
                    "pending tasks","tasks","pending reminders" -> PlanSource.TASKS
                    else -> return null
                }
                if(important && source in setOf(PlanSource.CALLS,PlanSource.TASKS)) return null
                PlanItem(source,important)
            }
        }
        return steps.takeIf { steps.map { it.label.lowercase() }.distinct().size==steps.size }
    }
    fun duplicate(task:Memory,rows:List<Memory>)=rows.any {
        it.kind==Kind.TASK && it.text.equals(task.text,true) &&
            it.due?.withSecond(0)?.withNano(0)==task.due?.withSecond(0)?.withNano(0)
    }
    fun digest(lines:List<String>,empty:String):String {
        if(lines.isEmpty()) return empty
        return lines.take(3).joinToString("\n") { it.replace(Regex("""\s+""")," ").take(150) }+
            if(lines.size>3) "\nAnd "+(lines.size-3)+" more." else ""
    }
}
