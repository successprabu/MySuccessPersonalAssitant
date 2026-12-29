package com.mysuccessai.voice

sealed class Request {
    data class Video(val query: String, val play: Boolean) : Request()
    data class Inbox(val view: InboxView, val open: Boolean, val latest: Boolean) : Request()
    data class Reply(val view: InboxView, val text: String) : Request()
    data class Compose(val sms: Boolean, val text: String) : Request()
    data class Forward(val sms: Boolean) : Request()
    data class Launch(val name: String) : Request()
    object Home : Request()
}

object AssistantRules {
    private const val source = "(whatsapp|sms|text messages?)"
    private val wa = Regex("""\b(?:what['’]?s? ?(?:app|up)|whatsap|whatsupp)\b|வாட்ஸ்? ?அப்|வாட்ஸ்அப்""")
    private val video = Regex("""(?:(?:open |launch )?youtube (?:and )?)?(play|search(?: for)?|find on youtube) (.+)""")
    private val read = Regex("""(?:open $source (?:and |then )?)?(?:read(?: out)?|give|show|tell|check|speak)(?: me)?(?: all)?(?: my| the)?(?: (unread|new|latest|last))?(?: $source)?(?: messages?| notifications?)?(?: (?:from|on|in) $source)?(?: aloud)?""")
    private val draft = Regex("""(?i)^(?:hey success[, ]+)?(?:please )?reply(?: to)?(?: (?:my |the )?(?:last |latest )?(whats? ?app|sms|text)(?: message)?)?(?: (?:with|saying))?[:, ]*(.*)$""")
    private val write = Regex("""(?i)(?:hey success[, ]+)?(?:please )?(?:send|write|draft) (?:a )?(whats? ?app|sms|text)(?: message)?(?: saying| with)?[:, ]+(.+)""")
    private val forward = Regex("""(?:forward|resend|share)(?: the| my)?(?: last| latest| this)?(?: message| it)? (?:via|on|by|to|through|using) $source""")
    private fun view(word: String) = when {
        word.startsWith("what") -> InboxView.WHATSAPP
        word.isBlank() -> InboxView.ALL
        else -> InboxView.SMS
    }
    fun parse(raw: String): Request? {
        val s = NaturalLanguage.normalize(raw).replace(wa,"whatsapp").replace("you tube","youtube")
            .replace(", and "," and ")
        if (s in setOf("go home","close app","close this app","close youtube","close whatsapp","home screen","முகப்பு திரை")) return Request.Home
        if (s.startsWith("reply ") || s=="reply" || s.startsWith("reply,")) {
            draft.matchEntire(raw.trim())?.let {
                return Request.Reply(view(it.groupValues[1].lowercase()),it.groupValues[2].trim())
            }
        }
        write.matchEntire(raw.trim())?.let {
            return Request.Compose(view(it.groupValues[1].lowercase()) == InboxView.SMS,it.groupValues[2].trim())
        }
        forward.matchEntire(s)?.let { return Request.Forward(it.groupValues[1]!="whatsapp") }
        read.matchEntire(s)?.let {
            val g = it.groupValues
            val sources = listOf(g[1],g[3],g[4]).filter(String::isNotBlank).map(::view).distinct()
            if (sources.size > 1) return null
            if (sources.isNotEmpty() || (g[2].isNotEmpty() && "message" in s))
                return Request.Inbox(sources.firstOrNull() ?: InboxView.ALL,g[1].isNotEmpty(),g[2] in listOf("last","latest"))
        }
        if (s in listOf("whatsapp செய்திகள் படி","whatsapp மெசேஜ் படி","whatsapp செய்திகளை படி"))
            return Request.Inbox(InboxView.WHATSAPP,false,false)
        if (s=="குறுஞ்செய்திகளை படி") return Request.Inbox(InboxView.SMS,false,false)
        video.matchEntire(s)?.let {
            val play = it.groupValues[1]=="play"
            if (play || "youtube" in s) {
                val q = it.groupValues[2].removePrefix("youtube for ").removeSuffix(" on youtube").removeSuffix(" in youtube").trim()
                if (q.isNotBlank()) return Request.Video(q,play)
            }
        }
        Regex("""(?:யூடியூப்|youtube)(?:ல்| இல்)? (.+) (?:போடு|இயக்கு|பிளே பண்ணு)""").matchEntire(s)?.let {
            return Request.Video(it.groupValues[1],true)
        }
        Regex("""(?:open|launch|start) (?:the )?(.+?)(?: app)?""").matchEntire(s)?.let {
            val name = it.groupValues[1]
            if (name == "whatsapp") return Request.Launch(name)
            if (name !in setOf("messages","memory") &&
                Commands.parse(s) !is Command.Open && " and " !in name) return Request.Launch(name)
        }
        return null
    }
}
