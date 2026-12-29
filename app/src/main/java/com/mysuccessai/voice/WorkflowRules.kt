package com.mysuccessai.voice

import org.json.JSONArray

data class Routine(val name:String,val script:String)
sealed class FlowStep {
    data class Launch(val name:String):FlowStep()
    data class Control(val action:DeviceAction):FlowStep()
    data class Wait(val seconds:Int):FlowStep()
}
object WorkflowRules {
    private val separator=Regex("""(?i)(?:\s*,?\s+(?:and then|then|பிறகு|அடுத்து)\s+|\s*[\n;]\s*)""")
    private val blocked=Regex("""(?i)(?:^|\s)(?:never|do not|don['’]?t|cancel|stop workflow|வேண்டாம்)(?:\s|$)""")
    private val start=Regex("""(?i)^(?:open|launch|start|switch to|volume|set|pause|resume|play music|next track|previous track|wait|திற|பாடலை நிறுத்து)\s""")
    val taps=setOf("home","search","library","subscriptions","shorts","explore","videos","playlists",
        "music","history","chats","updates","channels","photos","albums","inbox","favorites","favourites",
        "starred","saved","downloads","categories","trending","full screen","exit full screen","captions","comments","தேடு","முகப்பு")
    val media=setOf(Op.PAUSE,Op.PLAY,Op.NEXT,Op.PREVIOUS,Op.VOLUME)
    val screen=setOf(Op.UP,Op.DOWN,Op.TAP,Op.SEARCH)
    fun inline(raw:String):Boolean {
        val s=raw.trim().replaceFirst(Regex("(?i)^(?:hey success[, ]+)?(?:please )?"),"")
        return start.containsMatchIn(s) && (separator.containsMatchIn(s) || Regex("""(?i)\s(?:and )?then[.!?]?$""").containsMatchIn(s))
    }
    fun parse(raw:String):List<FlowStep> {
        require(raw.length<=600 && !blocked.containsMatchIn(raw)) { "Use a positive command up to 600 characters." }
        val parts=raw.trim().replaceFirst(Regex("(?i)^(?:hey success[, ]+)?(?:please )?"),"").split(separator)
        require(parts.size in 2..8) { "Use 2–8 steps separated by then or new lines." }
        var external=false
        var wait=0
        return parts.mapIndexed { index,part ->
            val s=PrivateRules.mixed(part.trim().trimEnd('.','!',',','?'))
            val last=index==parts.lastIndex
            val error="Check step "+(index+1)+"."
            require(s.isNotBlank() && !s.any(Char::isISOControl) && !MessageRules.sensitive(s)) { "$error Empty or sensitive text." }
            val seconds=Regex("""(?i)wait (1|2|3|4|5|one|two|three|four|five) seconds?""").matchEntire(s)?.groupValues?.get(1)?.lowercase()
            if(seconds!=null) {
                val duration=seconds.toIntOrNull() ?: listOf("","one","two","three","four","five").indexOf(seconds)
                wait+=duration
                require(index>0 && !last && wait<=10) { "$error Wait between actions for up to ten seconds total." }
                return@mapIndexed FlowStep.Wait(duration)
            }
            val a=DeviceRules.screen(s) ?: DeviceRules.parse(s)
            if(a!=null) {
                when(a.op) {
                    in media -> require(!external) { "$error Put media controls before opening apps." }
                    Op.WIFI,Op.BLUETOOTH,Op.MAP -> require(last && !external) { "$error Settings or directions must finish a phone-only sequence." }
                    Op.HOME -> require(last && external) { "$error Home must finish an app sequence." }
                    in screen -> {
                        require(external) { "$error Open the intended app first." }
                        if(a.op==Op.TAP) require(a.arg in taps) { "$error Unsupported navigation label." }
                        if(a.op==Op.SEARCH) require(last) { "$error Search text must be last. Submit it yourself." }
                    }
                    else -> error("$error Unsupported control.")
                }
                return@mapIndexed FlowStep.Control(a)
            }
            val name=Regex("""(?i)(?:open|launch|switch to|start|திற) ([\p{L}\p{M}0-9 .&+_-]{1,60})""").matchEntire(s)?.groupValues?.get(1)
            require(!name.isNullOrBlank() && DeviceRules.labelKey(name).isNotEmpty()) { "$error Unsupported step. Nothing was run." }
            external=true
            FlowStep.Launch(name)
        }
    }
    fun label(step:FlowStep):String=when(step) {
        is FlowStep.Launch -> "Open "+step.name
        is FlowStep.Wait -> "Wait "+step.seconds+" seconds"
        is FlowStep.Control -> when(step.action.op) {
            Op.HOME -> "Return to home screen"
            Op.WIFI -> "Open Wi-Fi settings"
            Op.BLUETOOTH -> "Open Bluetooth settings"
            Op.MAP -> "Directions to "+step.action.arg
            Op.SEARCH -> "Fill search with "+step.action.arg
            Op.TAP -> "Tap "+step.action.arg
            Op.VOLUME -> "Media volume "+step.action.arg+" percent"
            Op.UP,Op.DOWN -> "Scroll "+step.action.op.name.lowercase()
            else -> step.action.op.name.lowercase()+" media"
        }
    }
    fun encode(rows:List<Routine>)=JSONArray().apply {
        rows.forEach { put(JSONArray().put(it.name).put(it.script)) }
    }.toString()
    fun decode(raw:String):List<Routine> {
        val a=JSONArray(raw)
        return List(a.length()) { i -> a.getJSONArray(i).let { Routine(it.getString(0),it.getString(1)) } }
    }
}
