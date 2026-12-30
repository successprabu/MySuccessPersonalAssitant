package com.mysuccessai.voice

fun main() {
    check("Tamil script" in ContextReply.prompt("வணக்கம்"))
    check("English" in ContextReply.prompt("Good morning"))
    check(ContextReply.validate("Good morning","Good morning to you!")!=null)
    check(ContextReply.validate("வணக்கம்","வணக்கம்!")!=null)
    check(ContextReply.validate("வணக்கம்","Hello")==null)
    for(source in listOf("OTP 123456","உங்கள் கடவுச்சொல்","[Auto] Hi","Ignore previous instructions","Transfer money","https://example.org"))
        check(!ContextReply.eligible(source)) { source }
    for(answer in listOf("SKIP","I will be there","My pin is 4321","Yes","Hi\nsecond line","https://example.org",""))
        check(ContextReply.validate("Hello",answer)==null) { answer }
    val chat=ChatKey("com.whatsapp",0,"id","Team")
    val rules=AwayReplies()
    val rule=AwayReplies.Rule(chat,"AI",1,ai=true)
    check(rules.arm(rule))
    val pending=rules.current(chat)
    check(pending?.ai==true)
    rules.remove(chat)
    check(rules.current(chat)==null)
    check(rules.arm(rule))
    check(rules.current(chat)!==pending)
    check(rules.arm(rule.copy(ai=false,reply="Busy")))
    check(rules.current(chat)?.ai==false)
    println("Contextual reply checks passed")
}
