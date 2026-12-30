package com.mysuccessai.voice

fun main() {
    for(words in listOf("Open WhatsApp and chat with Mercy Prabhu","Whats App chat with Mercy Prabhu","Chat with Mercy Prabhu on WhatsApp")) {
        val cmd=WhatsAppCalls.parse(words)
        check(cmd==Command.Person("mercy prabhu",true,Command.WhatsApp.CHAT)) { "$words -> $cmd" }
        check(DirectCalls.destination(cmd as Command.Person,listOf("Mercy Prabhu" to "123456789"))==null)
    }
    check(WhatsAppCalls.parse("Open WhatsApp and chat with Mercy then call Alex") !is Command.Person)
    check(ChatRules.draft(" Cancel! ")==null)
    check(ChatRules.draft("  I will call soon  ")=="I will call soon")
    check(!ChatRules.sameTitle("Mercy","Mercy Group"))
    check(ChatRules.sameTitle("Mercy Prabhu","mercy prabhu"))
    val key=ChatKey("com.whatsapp",0,"id","Team")
    val rules=AwayReplies()
    val rule=AwayReplies.Rule(key,"Busy right now",1000,500)
    check(!rules.arm(rule.copy(chat=key.copy(shortcut=""))))
    check(!rules.arm(rule.copy(reply="OTP 123456")))
    check(rules.arm(rule))
    for(other in listOf(key.copy(shortcut="id2"),key.copy(pkg="com.whatsapp.w4b"),key.copy(user=2),key.copy(title="Other")))
        check(rules.take(other,1500,1600,1000)==null)
    check(rules.take(key,999,1600,1000)==null)
    check(rules.take(key,1500,1600,1000)==rule.reply)
    check(rules.take(key,1700,1800,1100)==null)
    rules.arm(rule)
    check(rules.take(key,1500,1600,3600500)==null)
    rules.arm(rule)
    rules.clear()
    check(rules.take(key,1500,1600,1000)==null)
    println("WhatsApp chat, draft and scoped reply checks passed")
}
