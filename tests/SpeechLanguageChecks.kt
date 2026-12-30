package com.mysuccessai.voice

fun main() {
    check(SpeechLanguages.attempts(true,true)==listOf("ta-IN","ta-IN","ta"))
    check(SpeechLanguages.attempts(true,false)==listOf("ta-IN","ta"))
    check(SpeechLanguages.attempts(false,false)==listOf("en-IN"))
    check(SpeechLanguages.attempts(false,true)==listOf("en-IN","en-IN"))
    check("on-device" in SpeechLanguages.reason(12,"Tamil",true))
    check("pack" in SpeechLanguages.reason(13,"Tamil",true))
    println("Speech language checks passed")
}
