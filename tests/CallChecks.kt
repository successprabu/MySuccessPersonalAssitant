package com.mysuccessai.voice

import java.util.Calendar

fun main() {
    val commands = mapOf(
        "Answer call" to CallTask.ANSWER,
        "Reject the call" to CallTask.DECLINE,
        "Busy reply" to CallTask.BUSY,
        "தவறிய அழைப்புகள்" to CallTask.MISSED,
        "இன்றைய அழைப்புகள்" to CallTask.SUMMARY,
        "திரும்ப அழை" to CallTask.CALLBACK,
        "அழைப்பை நிராகரி" to CallTask.DECLINE,
        "add contact" to CallTask.CONTACT,
        "remind me to call back in 15 minutes" to CallTask.REMIND
    )
    commands.forEach { (s,t) -> check(CallRules.task(NaturalLanguage.normalize(s)) == t) }
    for (phrase in listOf("don't answer","reject call tomorrow","answer call and hang up","call Ravi",
        "remind me to call back in 0 minutes","remind me to call back in 181 minutes"))
        check(CallRules.task(phrase) == null)
    check(CallRules.minutes("remind me to call back after 30 minutes") == 30)
    check(CallRules.button("Answer") == CallTask.ANSWER)
    check(CallRules.button("Decline") == CallTask.DECLINE)
    check(CallRules.button("Hang up") == null)
    check(CallRules.button("Reply") == null)
    check(CallRules.missedLabel("2 missed calls"))
    check(CallRules.missedLabel("தவறிய அழைப்பு"))
    check(!CallRules.missedLabel("Calling"))
    check(CallRules.caller("Incoming call","Amma") == "Amma")
    check(CallRules.caller("Ravi","Missed call") == "Ravi")
    check(CallRules.caller("Missed call","") == "")
    check(CallRules.phone("Ravi") == null)
    check(CallRules.phone("*123#") == null)
    check(CallRules.phone("+91 12345-67890") == "+911234567890")
    val midnight = Calendar.getInstance().apply { clear(); set(2026,11,29,0,0,0) }.timeInMillis
    val alerts = listOf(-1L,0L,1000L,3000L).map { CallAlert(midnight+it,"Caller",it == 1000L) }
    val rows = CallRules.today(alerts,midnight+2000)
    check(rows.size == 2 && rows.first().missed && rows.last().time == midnight)
    println("Call command, action, identity and day-boundary checks passed")
}
