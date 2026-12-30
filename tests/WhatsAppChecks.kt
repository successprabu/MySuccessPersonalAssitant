package com.mysuccessai.voice

fun main() {
    fun expect(text:String,name:String,kind:Command.WhatsApp) {
        val person=WhatsAppCalls.parse(text)
        check(person==Command.Person(name,true,kind)) { "$text -> $person" }
        check(DirectCalls.destination(person as Command.Person,listOf(name to "+10000000000"))==null)
    }
    val audio=Command.WhatsApp.AUDIO
    val video=Command.WhatsApp.VIDEO
    expect("WhatsApp call Mercy Prabhu","mercy prabhu",audio)
    expect("WhatsApp video call Mercy Prabhu","mercy prabhu",video)
    expect("Open WhatsApp and call Mercy","mercy",audio)
    expect("Hey Success, open Whats App and then video call Mercy","mercy",video)
    expect("Could you please call Mercy on WhatsApp?","mercy",audio)
    expect("make a video call to Mercy via WhatsApp","mercy",video)
    expect("மெர்சிக்கு வாட்ஸ்அப் வீடியோ கால் பண்ணு","மெர்சி",video)
    for(s in listOf("WhatsApp call","WhatsApp call Mercy then call Ravi","never WhatsApp call Mercy",
        "WhatsApp call 12345","do not call Mercy on WhatsApp","WhatsApp call Mercy and Ravi"))
        check(WhatsAppCalls.parse(s) !is Command.Person) { s }
    for(s in listOf("Open WhatsApp","Call Mercy","Read WhatsApp messages","Send WhatsApp message to Mercy saying call me"))
        check(WhatsAppCalls.parse(s)==null)
    check(WakeRules.minutes(0)==0 && WakeRules.minutes(-1)==15 && WakeRules.minutes(60)==60)
    println("WhatsApp routing, SIM separation and session checks passed")
}
