package com.mysuccessai.voice

fun main() {
    val examples = mapOf(
        "Hey Success, open YouTube." to Command.Open(Command.Target.YOUTUBE),
        "யூடியூப் திற" to Command.Open(Command.Target.YOUTUBE),
        "YouTube open pannu" to Command.Open(Command.Target.YOUTUBE),
        "வாட்ஸ்அப் ஓபன் பண்ணு" to Command.Open(Command.Target.WHATSAPP),
        "Open WhatsApp" to Command.Open(Command.Target.WHATSAPP),
        "Open camera" to Command.Open(Command.Target.CAMERA),
        "கேமரா திற" to Command.Open(Command.Target.CAMERA),
        "open contacts" to Command.Open(Command.Target.CONTACTS),
        "volume up" to Command.Volume(true),
        "சத்தம் கூட்டு" to Command.Volume(true),
        "சத்தம் குறை" to Command.Volume(false),
        "decrease volume" to Command.Volume(false),
        "turn on flashlight" to Command.Torch(true),
        "switch the torch off" to Command.Torch(false),
        "டார்ச் ஆஃப்" to Command.Torch(false),
        "டார்ச் ஆன்" to Command.Torch(true),
        "set alarm for 6:30 AM" to Command.Alarm(6,30),
        "Set an alarm at 12 PM" to Command.Alarm(12,0),
        "set alarm for 12:05 a.m." to Command.Alarm(0,5),
        "காலை 7 மணிக்கு அலாரம் வை" to Command.Alarm(7,0),
        "மாலை 6 மணிக்கு அலாரம் வை" to Command.Alarm(18,0),
        "set alarm for seven pm" to Command.Alarm(19,0),
        "set alarm for 18:45" to Command.Alarm(18,45),
        "Call Amma" to Command.Person("amma",true),
        "அம்மா கால் பண்ணு" to Command.Person("அம்மா",true),
        "அம்மா தேடு" to Command.Person("அம்மா",false),
        "find Ravi" to Command.Person("ravi",false),
        "search for contact John" to Command.Person("john",false)
    )
    examples.forEach { (text, expected) ->
        val result = Commands.parse(text)
        check(result == expected) { "$text -> $result (expected $expected)" }
    }
    val invalid = listOf("", "call", "do not call", "don't open camera", "never call Ravi",
        "volume up and open camera", "turn flashlight", "set alarm for 7", "alarm 25:00",
        "alarm 13 PM", "alarm 8:65 AM", "Call *123#", "open my banking app", "how do I open YouTube")
    invalid.forEach { check(Commands.parse(it) is Command.Hint) { it } }
    println("Passed ${examples.size + invalid.size} command checks")
}
