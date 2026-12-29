package com.mysuccessai.voice

import org.json.JSONArray
import org.json.JSONObject

fun main() {
    for (phrase in listOf("Open Bluetooth settings.","Open blue tooth setting", "Open the Bluetooth settings!",
        "show my blue-tooth settings","bluetooth", "Open Bluetooth Settings")) {
        check(DeviceRules.parse(phrase)?.op==Op.BLUETOOTH) { phrase }
    }
    for (phrase in listOf("Open Wi-Fi settings.", "Open Wi‑Fi settings", "open Wi Fi setting",
        "go to wifi settings","WiFi","open the WI FI settings")) {
        check(DeviceRules.parse(phrase)?.op==Op.WIFI) { phrase }
    }
    for (phrase in listOf("Do not open Bluetooth settings","call Wi Fi","open WiFi analyzer","open settings","open"))
        check(ConversationRules.network(phrase)==null)
    check(ConversationRules.recover("open blue",listOf("Open blue tooth settings"))=="Open Bluetooth settings")
    check(ConversationRules.recover("open wi",listOf("open WiFi settings"))=="Open Wi-Fi settings")
    check(ConversationRules.recover("open settings",listOf("wifi","bluetooth"))=="open settings")
    check(ConversationRules.recover("call",listOf("call Sam"))=="call")
    check(ConversationRules.fragment("call"))
    check(ConversationRules.clippedCall("Call Alex Taylor","call Alex"))
    check(ConversationRules.clippedCall("Do not call Sam","Call Sam"))
    check(!ConversationRules.clippedCall("call Alex","call Alex Taylor"))
    check(ConversationRules.sender("Alex Jones","Alex") && !ConversationRules.sender("Alexa","Alex"))
    check(ConversationRules.named("read whatsapp messages from alex")==("whatsapp" to "alex"))
    check(ConversationRules.named("read emails from alex")==("emails" to "alex"))
    check(ConversationRules.replyDelay("remind me to reply in 30 minutes")==30L)
    check(ConversationRules.replyDelay("remind me to reply after 2 hours")==120L)
    check(ConversationRules.replyDelay("remind me to reply in 0 minutes")==null)
    check(ConversationRules.mapping("Remember that Anita is my wife")==("my wife" to "Anita"))
    check(ConversationRules.mapping("Remember my manager is Sam")==("my manager" to "Sam"))
    check(ConversationRules.mapping("Learn Alix means Alex")==("Alix" to "Alex"))
    check(ConversationRules.mapping("Sam means 12345")==null)
    val records=listOf(Memory("Mum means Anita",Kind.ALIAS),Memory("Existing note"))
    check(MemoryRules.decode(MemoryRules.encode(records))==records)
    check(JSONArray(WakeRules.conversationGrammar).length()>JSONArray(WakeRules.GRAMMAR).length())
    fun sample(s:String)=JSONObject().put("text",s).put("result",JSONArray(s.split(" ").map { JSONObject().put("conf",.96) })).toString()
    check(WakeRules.detect(sample("go back"))==null)
    check(WakeRules.detect(sample("go back"),true)==WakeAction.BACK)
    check(WakeRules.detect(sample("call Alex"),true)==null)
    check(WakeRules.detect(sample("send message"),true)==null)
    check(WakeRules.detect(sample("do not go back"),true)==null)
    println("Settings variants, follow-ups, sender matching, reminders, aliases and wake limits passed")
}
