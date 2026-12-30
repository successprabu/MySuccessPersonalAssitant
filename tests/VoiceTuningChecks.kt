package com.mysuccessai.voice

fun main() {
    check(VoiceTuning.calibrate(List(16){20},List(30){300})==70)
    check(VoiceTuning.calibrate(List(16){200},List(30){210})==null)
    check(VoiceTuning.calibrate(emptyList(),listOf(12))==null)
    check(VoiceTuning.rms(shortArrayOf(-300,300),2)==300)
    check(VoiceTuning.alternatives(listOf("","Call Mercy"," Call mercy ","call Messi"))==listOf("Call Mercy","call Messi"))
    check(VoiceTuning.interrupted("WhatsApp video call Mercy Prabhu","WhatsApp video call Mercy"))
    check(VoiceTuning.interrupted("don't open camera","open camera"))
    check(!VoiceTuning.interrupted("call","call Mercy"))
    val mercy="Mercy Prabhu" to "123456789"
    check(ContactMatch.candidates(listOf("Messi"),listOf(mercy)).single()==mercy)
    check(ContactMatch.candidates(listOf("Messi Prabu"),listOf(mercy)).single()==mercy)
    val gate=SilenceGate(3,70)
    var samples=0
    repeat(8) { gate.feed(ShortArray(1600){15},1600) { _,n->samples+=n } }
    check(samples==0)
    gate.feed(ShortArray(1600){60},1600) { _,n->samples+=n }
    check(samples==8000)
    for((line,kind) in listOf(
        "WhatsApp la Mercy ku message anupu" to Command.WhatsApp.CHAT,
        "Whats App la Mercy ku video call pannunga" to Command.WhatsApp.VIDEO,
        "வாட்ஸ்அப் ல Mercy க்கு கால் பண்ணு" to Command.WhatsApp.AUDIO)) {
        val result=WhatsAppCalls.parse(line)
        check(result==Command.Person("mercy",true,kind)) { "$line -> $result" }
    }
    for(line in listOf("WhatsApp la Mercy and John ku call pannu","WhatsApp la Mercy ku call vendam","WhatsApp la Mercy ku call pannu then send"))
        check(WhatsAppCalls.parse(line) !is Command.Person)
    println("Voice tuning checks passed")
}
