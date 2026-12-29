package com.mysuccessai.voice

fun main() {
    fun expect(phrase: String, action: Request?) {
        val actual = AssistantRules.parse(phrase)
        check(actual == action) { "$phrase returned $actual instead of $action" }
    }
    val wa = InboxView.WHATSAPP
    expect("open whatup and give unread message",Request.Inbox(wa,true,false))
    expect("Open WhatsApp and read my unread messages",Request.Inbox(wa,true,false))
    expect("Read the latest WhatsApp message",Request.Inbox(wa,false,true))
    expect("வாட்ஸ்அப் செய்திகள் படி",Request.Inbox(wa,false,false))
    expect("Read my latest SMS",Request.Inbox(InboxView.SMS,false,true))
    expect("read my text messages",Request.Inbox(InboxView.SMS,false,false))
    expect("Read unread messages from WhatsApp",Request.Inbox(wa,false,false))
    expect("open you tube and play song from tamil movie jailer",Request.Video("song from tamil movie jailer",true))
    expect("Play Jailer songs on YouTube", Request.Video("jailer songs",true))
    expect("யூடியூப் ஜெயிலர் பாடல் போடு", Request.Video("ஜெயிலர் பாடல்",true))
    expect("Search YouTube for travel",Request.Video("travel",false))
    expect("Open Spotify",Request.Launch("spotify"))
    expect("close youtube",Request.Home)
    expect("reply saying I'll call later!", Request.Reply(InboxView.ALL,"I'll call later!"))
    expect("Reply to WhatsApp with Thank you",Request.Reply(wa,"Thank you"))
    expect("Forward this message via WhatsApp",Request.Forward(false))
    expect("Resend via SMS",Request.Forward(true))
    expect("Send a WhatsApp message saying Hi there!",Request.Compose(false,"Hi there!"))
    expect("Send SMS saying Hello",Request.Compose(true,"Hello"))
    for (phrase in listOf("don't play music","do not read sms","read OTP","do not close app","open whatsapp and delete messages","read sms from whatsapp","call Alex")) expect(phrase,null)
    val call = Commands.parse(NaturalLanguage.normalize("Call Alex Taylor")) as Command.Person
    val row = "Alex Taylor" to "+1 (202) 555-0123"
    check(DirectCalls.destination(call,listOf(row))=="+12025550123")
    check(DirectCalls.destination(call,listOf(row,row))==null)
    check(DirectCalls.destination(call,listOf(row,"Alex Taylor" to "2025550102"))==null)
    check(DirectCalls.destination(call.copy(call=false),listOf(row))==null)
    check(DirectCalls.destination(call.copy(name="alex"),listOf(row))==null)
    for (n in listOf("112","*123#","2025550123,12","2025550123;12","")) {
        check(DirectCalls.destination(call,listOf(row.first to n))==null)
    }
    println("Phase 10 assistant and direct calling checks passed")
}
