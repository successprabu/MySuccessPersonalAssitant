package com.mysuccessai.voice

import org.json.JSONArray
import org.json.JSONObject

enum class Skill(val label: String) {
    TIME("Current time"), DATE("Today’s date"), BATTERY("Battery level"),
    CALL("Find contact to call"), APP("Open app"), VIDEO("Search YouTube"),
    WA("Review WhatsApp previews"), SMS("Review SMS previews"),
    WA_DRAFT("Draft WhatsApp message"), SMS_DRAFT("Draft SMS"), REPLY("Draft reply")
}

data class Step(val skill: Skill, val value: String = "") {
    val label get() = skill.label + if (value.isEmpty()) "" else " • $value"
}

object IntentPlanner {
    val facts = setOf(Skill.TIME,Skill.DATE,Skill.BATTERY)
    private val negation = Regex("""(?i)\b(?:no|not|never|cancel|don['’]?t|stop|ignore|avoid|instead)\b|வேண்டாம்|செய்யாதே""")
    private val invalid = Regex("""[\p{Cc}\p{Cf}]""")
    private val name = Regex("""[\p{L}\p{M}][\p{L}\p{M} .'-]{1,63}""")
    private val restricted = Regex("""(?i)\b(?:delete|erase|transfer|pay|purchase|password|passcode|otp|pin|bank|unlock)\b""")
    fun eligible(text: String) = text.length in 3..300 && !invalid.containsMatchIn(text) &&
        !negation.containsMatchIn(text) && !restricted.containsMatchIn(text) && !MessageRules.sensitive(text)

    fun payload(text: String): String {
        require(eligible(text))
        val kinds = JSONArray(Skill.values().map { it.name } + "UNKNOWN")
        val fields = JSONObject().put("action",JSONObject().put("type","string").put("enum",kinds))
            .put("value",JSONObject().put("type","string"))
        fun schema(props: JSONObject) = JSONObject().put("type","object").put("properties",props)
            .put("required",props.names()).put("additionalProperties",false)
        val format = schema(JSONObject().put("steps",JSONObject().put("type","array").put("items",schema(fields))
            .put("minItems",1).put("maxItems",3)))
        val instructions = """Classify one English, Tamil or Tanglish phone request. Never execute anything.
            TIME, DATE, BATTERY can be combined. Other actions must stand alone.
            WA and SMS mean review unread WhatsApp or text previews. Use empty value for these and time/date/battery.
            CALL needs a named contact. APP needs an app name. VIDEO needs a YouTube search phrase.
            WA_DRAFT, SMS_DRAFT and REPLY need message text. Copy values verbatim from the user, preserving case.
            Never invent a recipient or text. Use UNKNOWN for ambiguous, negative, unrelated, unsupported or unsafe requests.
            Return only JSON like {"steps":[{"action":"CALL","value":"Alex"}]}.""".trimIndent()
        return JSONObject().put("model",Mode.USB.model).put("stream",false).put("format",format)
            .put("options",JSONObject().put("temperature",0).put("num_predict",200))
            .put("messages",JSONArray().put(JSONObject().put("role","system").put("content",instructions))
                .put(JSONObject().put("role","user").put("content",text))).toString()
    }

    fun parse(text: String, output: String): List<Step>? = runCatching {
        require(eligible(text) && output.length<=1800 && output.trim().endsWith("}"))
        val token = org.json.JSONTokener(output)
        val root = token.nextValue() as JSONObject
        require(token.nextClean()=='\u0000' && root.length()==1)
        val steps = root.getJSONArray("steps")
        require(steps.length() in 1..3)
        val result = List(steps.length()) { index ->
            val obj = steps.getJSONObject(index)
            require(obj.length()==2)
            val kind = Skill.valueOf(obj.get("action") as String)
            val arg = (obj.get("value") as String).trim()
            require(arg.length<=180 && !invalid.containsMatchIn(arg) && text.contains(arg))
            if (steps.length()>1) require(kind in facts)
            when (kind) {
                Skill.CALL -> require(name.matches(arg))
                Skill.APP -> require(arg.length in 2..60)
                Skill.VIDEO, Skill.WA_DRAFT, Skill.SMS_DRAFT, Skill.REPLY -> require(arg.isNotBlank())
                else -> require(arg.isEmpty())
            }
            Step(kind,arg)
        }
        require(result.distinct().size==result.size)
        result
    }.getOrNull()

    fun localFacts(text: String): List<Step>? {
        val parts = text.split(Regex("""\s*(?:,| and then | and | plus | மற்றும் )\s*"""))
        if (parts.size !in 2..3) return null
        return parts.map {
            when(it.trim().removePrefix("tell me ").removePrefix("what is ").removePrefix("the ").removePrefix("my ")) {
                "time","current time","what time is it","மணி என்ன" -> Step(Skill.TIME)
                "date","today's date","இன்றைய தேதி" -> Step(Skill.DATE)
                "battery","battery level","battery percentage","பேட்டரி அளவு" -> Step(Skill.BATTERY)
                else -> return null
            }
        }.distinct()
    }

    fun resolveIndex(index: Int, position: Int, size: Int): Int = when(index) {
        5 -> position+1
        6 -> size-1
        else -> index
    }.takeIf { it in 0 until size } ?: -1

    fun approves(response: String) = response.lowercase().trim().trimEnd('.',',','!','?') in
        setOf("yes","yes please","confirm","yes call","ஆம்","ஆமாம்","சரி","aama")

    fun ordinal(s: String): Int? {
        val word = Regex("""(?:read|tell me|open) (?:the )?(first|second|third|fourth|fifth|next|last)(?: one| message)?""")
            .matchEntire(s)?.groupValues?.get(1) ?: return null
        return listOf("first","second","third","fourth","fifth","next","last").indexOf(word)
    }
    fun priority(s: String): InboxView? {
        if (!Regex("""(?:urgent|important|priority|முக்கிய)""").containsMatchIn(s) || negation.containsMatchIn(s)) return null
        if (!Regex("""^(?:open|check|show|read|summarize|review|any|are there|do i have|is there|tell me|give me|what|வாட்ஸ்அப்) """).containsMatchIn(s)) return null
        if (Regex("""\b(?:reply|send|forward|call|draft)\b""").containsMatchIn(s)) return null
        return when {
            Regex("whats? ?app|வாட்ஸ்அப்").containsMatchIn(s) -> InboxView.WHATSAPP
            "sms" in s || "text messages" in s -> InboxView.SMS
            "messages" in s -> InboxView.ALL
            else -> null
        }
    }
}
