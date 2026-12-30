package com.mysuccessai.voice

fun main() {
    val people=listOf("Mercy Prabhu","Mercy Mary")
    check(Dialogue.missing("Hey Success, call")==Dialogue.Route.PHONE)
    check(Dialogue.missing("Open WhatsApp and chat with")==Dialogue.Route.CHAT)
    check(Dialogue.route("Yes, but make it a WhatsApp video call.")==Dialogue.Route.VIDEO)
    check(Dialogue.route("No, use WhatsApp instead")==Dialogue.Route.AUDIO)
    check(Dialogue.route("Message her instead")==Dialogue.Route.CHAT)
    check(Dialogue.route("Make it a normal call")==Dialogue.Route.PHONE)
    check(Dialogue.route("வீடியோ கால்")==Dialogue.Route.VIDEO)
    check(Dialogue.contact("Mercy Prabhu")=="mercy prabhu")
    check(Dialogue.correction("No, I meant Mercy Mary")=="mercy mary")
    check(Dialogue.correction("Call Mercy instead")=="mercy")
    check(Dialogue.choice("That one",people)==null)
    check(Dialogue.choice("the second one",people)==1)
    check(Dialogue.choice("Mercy Mary",people)==1)
    check(Dialogue.choice("Mercy Mary",listOf("Mercy Mary","Mercy Mary"))==null)
    check(Dialogue.choice("yes but use whatsapp",listOf("Mercy"))==null)
    check(Dialogue.cancel("Never mind"))
    check(Dialogue.cancel("வேண்டாம்"))
    check(Dialogue.repeat("Say that again"))
    for(text in listOf("do not call her","don't send it","call Mercy and then Ravi","call her","yes","that one","cancel","1234567"))
        check(Dialogue.contact(text)==null) { text }
    check(Dialogue.clippedApproval("Yes but make it a video call","yes"))
    check(!Dialogue.clippedApproval("yes","yes"))
    println("Phase 27 dialogue checks passed")
}
