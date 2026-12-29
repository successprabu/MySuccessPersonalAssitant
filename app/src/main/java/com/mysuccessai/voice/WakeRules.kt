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
    fun stop(text: String) = NaturalLanguage.normalize(text) in setOf("stop listening","stop hands free","stop hands-free","கேட்பதை நிறுத்து")
    fun end(text: String) = NaturalLanguage.normalize(text) in setOf("end conversation","that's all","goodbye","போதும்")
    fun minutes(n: Int) = if (n in setOf(15,30,60)) n else 15
    fun canContinue(remaining: Int, visible: Boolean, enabled: Boolean, inChat: Boolean) =
        remaining > 0 && visible && enabled && inChat
}

// 100 ms frames. Keep a short lead-in and feed trailing quiet frames for Vosk endpointing.
class SilenceGate(profile: Int = 0) {
    private val threshold = SessionPolicy.energy(profile)
    private var quiet = 0
    private var previous: ShortArray? = null
    private var passing = false
    fun feed(frame: ShortArray, count: Int, consume: (ShortArray,Int) -> Unit) {
        if (count !in 1..frame.size) return
        var energy = 0L
        for (i in 0 until count) energy += frame[i].toLong()*frame[i]
        val voiced = energy >= count*threshold*threshold
        if (voiced) {
            if (!passing) previous?.let { consume(it,it.size) }
            passing = true
            quiet = 0
        }
        if (passing) {
            consume(frame,count)
            if (!voiced) {
                quiet += count
                if (quiet >= 24000) passing = false
            }
        }
        if (!passing) {
            if (previous?.size != count) previous = ShortArray(count)
            frame.copyInto(previous!!,0,0,count)
        }
    }
}
