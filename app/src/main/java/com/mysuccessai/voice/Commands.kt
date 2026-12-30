package com.mysuccessai.voice

import java.util.Locale

sealed class Command {
    enum class Target { YOUTUBE, WHATSAPP, CAMERA, CONTACTS }
    data class Open(val target: Target) : Command()
    data class Volume(val up: Boolean) : Command()
    data class Torch(val on: Boolean) : Command()
    data class Alarm(val hour: Int, val minute: Int) : Command()
    enum class WhatsApp(val label:String,val mime:String) {
        CHAT("WhatsApp chat",""),
        AUDIO("WhatsApp audio call","vnd.android.cursor.item/vnd.com.whatsapp.voip.call"),
        VIDEO("WhatsApp video call","vnd.android.cursor.item/vnd.com.whatsapp.video.call")
    }
    data class Person(val name: String, val call: Boolean, val whatsapp:WhatsApp?=null) : Command()
    data class Hint(val message: String) : Command()
}

object Commands {
    private val apps = mapOf(
        Command.Target.YOUTUBE to "you ?tube|யூ ?டியூப்|யூ ?ட்யூப்|யூடுப்",
        Command.Target.WHATSAPP to "whats? ?app|வாட்ஸ் ?அப்|வாட்ஸ்அப்|வாட்ஸப்",
        Command.Target.CAMERA to "camera|கேமரா",
        Command.Target.CONTACTS to "contacts|கான்டாக்ட்ஸ்|தொடர்புகள்"
    )
    private const val verb = "open|launch|start|ஓபன்|திற|திறக்கவும்"
    private const val doIt = "pannu|pannunga|பண்ணு|பண்ணுங்க|செய்"
    private const val torch = "(?:flash ?light|torch(?: light)?|ஃ?பிளாஷ் ?லைட்|டார்ச்(?: லைட்)?)"
    private const val volume = "(?:media volume|volume|sound|வால்யூம்|வால்யும்|சத்தம்|ஒலி)"
    private val alarmHint = Command.Hint("Say “Set alarm for 7:30 AM” or “Set alarm for 18:00”.")
    private val hours = listOf("zero","one","two","three","four","five","six","seven","eight","nine","ten","eleven","twelve")

    fun parse(input: String): Command {
        val s = input.lowercase(Locale.ROOT).replace(Regex("[.,!?।]"), "")
            .replace(Regex("\\s+"), " ").trim()
            .replaceFirst(Regex("^(?:(?:hey|hi|ஹே|ஹாய்) (?:success|சக்சஸ்|சக்ஸஸ்) )?(?:please )?"), "")
            .removeSuffix(" please")
        for ((target, names) in apps) {
            if (s.matches(Regex("(?:(?:$verb) (?:the )?(?:$names)|(?:$names) (?:$verb)(?: (?:$doIt))?)")))
                return Command.Open(target)
        }
        for (on in listOf(true,false)) {
            val state = if (on) "(?:on|ஆன்)" else "(?:off|ஆஃப்|ஆப்)"
            val change = if (on) "(?:increase|raise|up|கூட்டு|அதிகரி|ஏத்து|அதிகப்படுத்து)" else "(?:decrease|reduce|lower|down|குறை|குறைக்கவும்)"
            if (s.matches(Regex("(?:(?:turn|switch) )?(?:$state (?:the )?$torch|(?:the )?$torch $state)(?: (?:$doIt))?")))
                return Command.Torch(on)
            if (s.matches(Regex("(?:$change (?:the )?$volume|$volume $change)(?: (?:$doIt))?")))
                return Command.Volume(on)
        }
        if ("alarm" in s || "அலாரம்" in s) return alarm(s)
        val call = Regex("(?:call|dial|கால்) (.+)").matchEntire(s)
        val find = Regex("(?:find|search(?: for)?|look up) (?:contact )?(.+)").matchEntire(s)
        val suffix = Regex("(.+?) (?:call|கால்)(?: (?:$doIt))?").matchEntire(s)
        val lookup = Regex("(.+?) (?:தேடு|search)(?: (?:$doIt))?").matchEntire(s)
        val name = (call ?: find ?: suffix ?: lookup)?.groupValues?.get(1)
        if ((call!=null || suffix!=null) && name!=null && Regex("whats? ?app|வாட்ஸ் ?அப்|வாட்ஸப்").containsMatchIn(name))
            return Command.Hint("Say WhatsApp call followed by one contact name.")
        if (name != null && name.matches(Regex("[\\p{L}\\p{M}0-9 '+-]{1,64}")) &&
            !name.contains(Regex("\\b(?:and|then|don't|not|never|cancel|no)\\b")))
            return Command.Person(name, call != null || suffix != null)
        return Command.Hint("Command not recognized. See examples below.")
    }

    private fun alarm(s: String): Command {
        val time = Regex("(?:set (?:an? )?alarm(?: for| at)?|alarm(?: for)?|அலாரம்) (.+)")
            .matchEntire(s)?.groupValues?.get(1)
            ?: Regex("(.+?)(?: மணிக்கு)? (?:அலாரம்|alarm)(?: (?:செட்|set)(?: (?:$doIt))?| வை| வைக்கவும்)?")
                .matchEntire(s)?.groupValues?.get(1) ?: return alarmHint
        val match = Regex("(?:(காலை|மாலை|இரவு) )?([0-9]{1,2}|[a-z]+)(?::([0-9]{2}))?(?: ?([ap]) ?m)?")
            .matchEntire(time) ?: return alarmHint
        val (period, word, minutes, marker) = match.destructured
        var h = word.toIntOrNull() ?: hours.indexOf(word)
        val m = minutes.toIntOrNull() ?: 0
        if (m > 59 || h !in 0..23 || (period.isNotEmpty() && marker.isNotEmpty())) return alarmHint
        if (period.isNotEmpty() || marker.isNotEmpty()) {
            if (h !in 1..12) return alarmHint
            h = h % 12 + if (marker == "p" || period in listOf("மாலை","இரவு")) 12 else 0
        } else if (h in 1..12 && !(word.startsWith("0") && minutes.isNotEmpty())) return alarmHint
        return Command.Alarm(h,m)
    }
}
