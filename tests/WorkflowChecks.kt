package com.mysuccessai.voice

fun main() {
    val r=WorkflowRules
    val demo="Open YouTube then tap Search then search for Tamil songs"
    check(r.inline(demo))
    val plan=r.parse(demo)
    check(plan.first()==FlowStep.Launch("YouTube"))
    check(plan.last()==FlowStep.Control(DeviceAction(Op.SEARCH,"Tamil songs")))
    check(r.parse("Pause music\nSet volume to 20 percent").last()==FlowStep.Control(DeviceAction(Op.VOLUME,"20")))
    check(r.parse("pause music then open Wi-Fi settings").last()==FlowStep.Control(DeviceAction(Op.WIFI)))
    check(r.parse("open photos then wait two seconds then scroll down then open YouTube").size==4)
    check(r.parse("open YouTube பிறகு கீழே போ").last()==FlowStep.Control(DeviceAction(Op.DOWN)))
    check(!r.inline("send a message saying first then second"))
    check(!r.inline("delegate prepare quote then review"))
    check(!r.inline("Open Bluetooth settings"))
    for(s in listOf("open photos then send SMS","open photos then tap send","call Alex then open photos",
        "open gmail then search for OTP 123456","open photos then tap pay","open photos then wait 9 seconds",
        "open photos then go back","pause music then do not open photos","open photos then set volume to 20",
        "pause music then tap search","open settings then tap allow","open photos then search for test then scroll up",
        "open photos then","wait 2 seconds then open photos","open photos","open photos then tap confirm",
        "open photos then scroll down then wait 1 second","open photos then open   ",
        (1..9).joinToString(" then ") { "pause music" }))
        check(runCatching { r.parse(s) }.isFailure) { s }
    val saved=listOf(Routine("My music",demo))
    check(r.decode(r.encode(saved))==saved)
    println("Workflow parsing, step order, search limits, protected commands and storage passed")
}
