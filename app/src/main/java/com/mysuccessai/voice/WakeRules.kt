package com.mysuccessai.voice

import org.json.JSONObject

enum class WakeAction { WAKE, TIME, BATTERY, STOP, OPEN, HOME }

object WakeRules {
    const val GRAMMAR = """["hey success","hey success what time is it","hey success battery level","hey success stop listening","hey success open assistant","hey success go home","hey success close app","hey success close you tube","hey success close whats app","[unk]"]"""
    fun detect(result: String): WakeAction? {
        val json = runCatching { JSONObject(result) }.getOrNull() ?: return null
        val words = json.optJSONArray("result") ?: return null
        val text = json.optString("text").trim()
        if (words.length() != text.split(" ").size) return null
        for (i in 0 until words.length()) {
            val score = words.optJSONObject(i)?.optDouble("conf",0.0) ?: return null
            if (score !in 0.76..1.0) return null
        }
        return when(text) {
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
