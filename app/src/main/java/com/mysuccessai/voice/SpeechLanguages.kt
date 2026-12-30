package com.mysuccessai.voice

internal object SpeechLanguages {
    fun attempts(tamil:Boolean,mixed:Boolean)=buildList {
        val primary=if(tamil) "ta-IN" else "en-IN"
        add(primary)
        if(mixed) add(primary) // Same locale without automatic switching.
        if(tamil) add("ta")
    }

    fun reason(code:Int,language:String,offline:Boolean):String {
        val service=if(offline) "on-device speech service" else "speech service"
        return when(code) {
            12 -> "Your $service does not support $language for this request."
            13 -> "$language is temporarily unavailable. Check whether the speech pack is installed."
            else -> "Speech service error ($code)."
        }
    }
}
