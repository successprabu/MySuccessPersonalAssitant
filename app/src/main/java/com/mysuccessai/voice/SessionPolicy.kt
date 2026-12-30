package com.mysuccessai.voice

import java.util.Locale

object SessionPolicy {
    const val LOW_BATTERY = 15
    const val AWAY_LIMIT = 5*60*1000L

    fun lowBattery(capacity: Int, charging: Boolean) = !charging && capacity in 0..LOW_BATTERY
    fun expired(leftAt: Long, now: Long) = leftAt >= 0 && now-leftAt >= AWAY_LIMIT
    fun remaining(until: Long, now: Long) = ((until-now).coerceAtLeast(0)+59999)/60000
    fun energy(profile: Int) = when(profile) {
        1 -> 40L
        2 -> 160L
        else -> 75L
    }
    private val spaces = Regex("\\s+")
    private val prefix = Regex("^(?:hey success|ஹே சக்சஸ்|ஹே சக்ஸஸ்)[, ]+")
    private val polite = Regex("^(?:(?:could|would|can) you |i'd like you to |i want to )?(?:please )?")
    private val volume = Regex("^turn (up|down) (?:the )?(?:media )?volume$")
    private val call = Regex("^give (.+) a call$")
    private val open = Regex("^(.+) திறந்து (?:விடு|காட்டு)$")
    private val mixed = Regex("^(.+) (?:open|ஓபன்) (?:pannunga|பண்ணுங்கள்)$")
    private val end = Regex("[?!.,।]+$")
    private val callPrefix = Regex("^(?:make a call to|connect me to|phone|call to|speak (?:to|with)|talk (?:to|with)|put me through to) (.+)$")
    private val mixedCall = Regex("^(.+?)(?:க்கு| ku)? (?:call|கால்) (?:pannu|pannunga|பண்ணு|பண்ணுங்க)$")
    private val startApp = Regex("^(?:take me to|go to|bring up) ")
    private val alarm = Regex("^wake me up (?:at|by) ")
    private val phone = Regex("^(?:open|launch) (?:the )?(you tube|youtube|whats app|whatsapp|camera|contacts) (?:app|application)$")
    private val tamil = Regex("^(.+) (?:திறக்கவும்|திறங்க|திறந்து விடுங்கள்|ஓபன் பண்ணுங்க)$")
    fun normalize(text: String): String {
        val value = text.lowercase(Locale.ROOT).replace('’','\'').trim().replace(spaces," ")
            .replace(end,"").replaceFirst(prefix,"").replaceFirst(polite,"")
            .removeSuffix(" please").removeSuffix(" for me")
            .replaceFirst(startApp,"open ").replaceFirst(volume,"volume $1")
            .replaceFirst(alarm,"set alarm for ").replaceFirst(call,"call $1")
            .replaceFirst(callPrefix,"call $1").replaceFirst(mixedCall,"call $1")
            .replaceFirst(open,"$1 திற").replaceFirst(mixed,"$1 open")
            .replaceFirst(phone,"open $1").replaceFirst(tamil,"$1 திற")
        return when (value) {
            "what's the time","tell me the time","what time is it now" -> "what time is it"
            "what's my battery percentage","how much battery is left","battery percentage" -> "battery level"
            "show me my meetings","what's on my calendar today" -> "today's meetings"
            "my morning briefing","give me my morning briefing" -> "morning briefing"
            "give me my evening briefing" -> "evening briefing"
            "டார்ச் லைட்டை ஆன் பண்ணு" -> "torch on"
            "டார்ச் லைட்டை ஆஃப் பண்ணு" -> "torch off"
            "இப்ப மணி என்ன" -> "மணி என்ன"
            "எனது செய்திகள்" -> "read messages"
            else -> value
        }
    }
}

// Time-based checks rather than a binder query per 100 ms audio frame.
class AudioPoll {
    private var nextRoute = 0L
    private var nextMode = 0L
    fun route(now: Long): Boolean {
        if (now < nextRoute) return false
        nextRoute = now+2000
        return true
    }
    fun mode(now: Long): Boolean {
        if (now < nextMode) return false
        nextMode = now+400
        return true
    }
}

// Measurements use the same 16 kHz mono PCM frames as the wake listener.
object VoiceTuning {
    fun rms(frame:ShortArray,n:Int):Int {
        if(n !in 1..frame.size) return 0
        var sum=0L
        for(i in 0 until n) sum+=frame[i].toLong()*frame[i]
        return kotlin.math.sqrt(sum.toDouble()/n).toInt()
    }
    fun calibrate(room:List<Int>,voice:List<Int>):Int? {
        if(room.size<8 || voice.size<15) return null
        val floor=room.sorted()[room.size/2]
        val speech=voice.sortedDescending()[voice.size/5]
        if(speech<45 || speech<floor*1.6 || speech>=30000) return null
        return (floor+(speech-floor)*0.18).toInt().coerceIn(32,220)
    }
    fun alternatives(values:List<String>)=values.map { it.trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }.take(5)
    fun interrupted(partial:String,final:String):Boolean {
        val p=NaturalLanguage.normalize(partial)
        val f=NaturalLanguage.normalize(final)
        if(p==f || f.isBlank()) return false
        val negative=Regex("""(?:^| )(?:never|not|don't|dont|cancel|stop|vendam|வேண்டாம்|நிறுத்து)(?: |$)""")
        if(negative.containsMatchIn(p) && !negative.containsMatchIn(f)) return true
        return (f.startsWith("call ") || f.startsWith("dial ") || f.startsWith("whatsapp ") ||
            f.startsWith("open whatsapp ")) && p.startsWith("$f ") && p.removePrefix("$f ") !in setOf("please","for me")
    }
}
