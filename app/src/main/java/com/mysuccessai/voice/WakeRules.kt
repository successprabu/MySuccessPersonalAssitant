package com.mysuccessai.voice

import org.json.JSONObject

enum class WakeAction { CANCEL, LABELS, WAKE, TIME, BATTERY, STOP, OPEN, HOME, BACK, RECENTS, CONTROL, DOWN, UP, SEARCH, PAUSE, PLAY, NEXT, PREVIOUS }

object WakeRules {
    const val GRAMMAR = """["hey success","hey success cancel","hey success list controls","hey success what time is it","hey success battery level","hey success stop listening","hey success open assistant","hey success go home","hey success close app","hey success close you tube","hey success close whats app","hey success go back","hey success recent apps","hey success control","hey success scroll down","hey success scroll up","hey success tap search","hey success pause music","hey success resume music","hey success next song","hey success previous song","hey success next track","hey success previous track","do not","don't","never","cancel","[unk]"]"""
    private val short = setOf("list controls","tap search","control","go back","recent apps","scroll down","scroll up","close app",
        "pause music","resume music","next track","previous track","stop listening","open assistant")
    // Keep negations in the acoustic vocabulary but never dispatch them.
    private val phrases=short + short.map { "do not $it" } + short.map { "don't $it" }
    val conversationGrammar=GRAMMAR.dropLast(1)+phrases.joinToString(",",prefix=",",postfix="]") { "\""+it+"\"" }
    fun detect(result: String, shortcuts:Boolean=false): WakeAction? {
        val json = runCatching { JSONObject(result) }.getOrNull() ?: return null
        val words = json.optJSONArray("result") ?: return null
        val text = json.optString("text").trim()
        if (words.length() != text.split(" ").size) return null
        for (i in 0 until words.length()) {
            val score = words.optJSONObject(i)?.optDouble("conf",0.0) ?: return null
            if (score !in 0.76..1.0) return null
        }
        // Two complete wakes can arrive in one final result when repeated quickly.
        if (text=="hey success hey success") return WakeAction.WAKE
        val phrase=if (shortcuts && text in short) "hey success $text" else text
        return when(phrase) {
            "hey success list controls" -> WakeAction.LABELS
            "hey success cancel" -> WakeAction.CANCEL
            "hey success go back" -> WakeAction.BACK
            "hey success recent apps" -> WakeAction.RECENTS
            "hey success control" -> WakeAction.CONTROL
            "hey success scroll down" -> WakeAction.DOWN
            "hey success scroll up" -> WakeAction.UP
            "hey success tap search" -> WakeAction.SEARCH
            "hey success pause music" -> WakeAction.PAUSE
            "hey success resume music" -> WakeAction.PLAY
            "hey success next song","hey success next track" -> WakeAction.NEXT
            "hey success previous song","hey success previous track" -> WakeAction.PREVIOUS
            "hey success" -> WakeAction.WAKE
            "hey success open assistant" -> WakeAction.OPEN
            "hey success go home", "hey success close app", "hey success close you tube", "hey success close whats app" -> WakeAction.HOME
            "hey success what time is it" -> WakeAction.TIME
            "hey success battery level" -> WakeAction.BATTERY
            "hey success stop listening" -> WakeAction.STOP
            else -> null
        }
    }
    fun greeting(text:String)=text.lowercase().trim().trimEnd('.',',','!','?')
        .replace(Regex("\\s+")," ") in setOf("hey success","ஹே சக்சஸ்","ஹே சக்ஸஸ்")
    fun stop(text: String) = NaturalLanguage.normalize(text) in setOf("stop listening","stop hands free","stop hands-free","கேட்பதை நிறுத்து")
    fun end(text: String) = NaturalLanguage.normalize(text) in setOf("end conversation","that's all","goodbye","போதும்")
    fun minutes(n: Int) = if (n in setOf(0,15,30,60)) n else 15
    fun canContinue(remaining: Int, visible: Boolean, enabled: Boolean, inChat: Boolean) =
        remaining > 0 && visible && enabled && inChat
}

// Retain up to 400 ms in memory so a soft onset survives the energy gate.
// The ring copies samples because AudioRecord reuses its input buffer.
class SilenceGate(private val profile: Int = 0, calibrated:Int=75) {
    private val base=if(profile==3) calibrated.coerceIn(32,220) else SessionPolicy.energy(profile).toInt()
    private var floor=base/2.0
    private var quiet = 0
    private val lead = ShortArray(6400)
    private var head = 0
    private var filled = 0
    private var passing = false

    fun feed(frame: ShortArray, count: Int, consume: (ShortArray,Int) -> Unit) {
        if (count !in 1..frame.size) return
        val rms=VoiceTuning.rms(frame,count)
        val threshold=if(profile==3) (floor*1.65).coerceIn(base*0.72,base*1.45) else base.toDouble()
        val voiced=rms>=threshold
        if(profile==3 && !voiced) floor=0.94*floor+0.06*rms
        if (!passing && !voiced) {
            var pos=0
            while(pos<count) {
                val n=minOf(count-pos,lead.size-head)
                frame.copyInto(lead,head,pos,pos+n)
                head=(head+n)%lead.size
                filled=minOf(lead.size,filled+n)
                pos+=n
            }
            return
        }
        if (!passing && filled>0) {
            if (filled==lead.size && head>0) {
                val ordered=ShortArray(filled)
                lead.copyInto(ordered,0,head)
                lead.copyInto(ordered,filled-head,0,head)
                consume(ordered,filled)
            } else consume(lead,filled)
            head=0
            filled=0
        }
        passing=true
        consume(frame,count)
        quiet=if(voiced) 0 else quiet+count
        if (quiet>=32000) passing=false
    }
}
