package com.mysuccessai.voice

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import java.net.InetSocketAddress

fun main() {
    val input = "Could you ring Alex for me?"
    val call = """{"steps":[{"action":"CALL","value":"Alex"}]}"""
    check(IntentPlanner.parse(input,call)==listOf(Step(Skill.CALL,"Alex")))
    check(IntentPlanner.parse(input,call.replace("Alex","Ali"))==null)
    check(IntentPlanner.parse(input,call.replace("CALL","SEND"))==null)
    check(IntentPlanner.parse(input,call.replace("Alex",""))==null)
    check(IntentPlanner.parse(input,call+"{}")==null)
    check(IntentPlanner.parse(input,call.replace("Alex","Alex\",\"extra\":\"bad"))==null)
    check(IntentPlanner.parse(input,"""{"steps":[{"action":"CALL","value":"Alex"},{"action":"TIME","value":""}]}""")==null)
    check(IntentPlanner.parse("Time and date","""{"steps":[{"action":"TIME","value":""},{"action":"DATE","value":""}]}""")?.size==2)
    for (bad in listOf("do not ring Alex","don't call Alex","send otp 456789","cancel","password test","வேண்டாம்","a".repeat(301)))
        check(!IntentPlanner.eligible(bad))
    check(IntentPlanner.localFacts("time and battery level")?.map { it.skill }==listOf(Skill.TIME,Skill.BATTERY))
    check(IntentPlanner.localFacts("time and call Alex")==null)
    check(IntentPlanner.priority("open whatsapp and tell me if anything is urgent")==InboxView.WHATSAPP)
    check(IntentPlanner.priority("don't read urgent messages")==null)
    check(IntentPlanner.ordinal("read the first one")==0)
    check(IntentPlanner.ordinal("read next")==5)
    check(IntentPlanner.resolveIndex(5,0,2)==1)
    check(IntentPlanner.resolveIndex(5,1,2)==-1)
    check(IntentPlanner.resolveIndex(6,-1,0)==-1)
    check(IntentPlanner.resolveIndex(6,-1,3)==2)
    check(IntentPlanner.approves("Yes!") && IntentPlanner.approves("ஆம்"))
    for (s in listOf("first","one","no","yes no","not now")) check(!IntentPlanner.approves(s))
    check(IntentPlanner.ordinal("read the sixth one")==null)
    check(NaturalLanguage.normalize("I want to speak with Alex")=="call alex")
    val payload=IntentPlanner.payload(input)
    val json=JSONObject(payload)
    check(json.getString("model")=="gemma3:4b" && json.has("format"))
    check(json.getJSONArray("messages").length()==2)
    val server=HttpServer.create(InetSocketAddress("127.0.0.1",11434),0)
    server.createContext("/api/chat") { exchange ->
        val valid=exchange.requestHeaders["Authorization"]==null && exchange.requestBody.bufferedReader().readText()==payload
        val bytes=JSONObject().put("message",JSONObject().put("content",call)).toString().toByteArray()
        exchange.sendResponseHeaders(if (valid) 200 else 400,bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    try {
        val raw=ChatRequest().send(Mode.USB,payload,"")
        check(IntentPlanner.parse(input,raw)==listOf(Step(Skill.CALL,"Alex")))
    } finally { server.stop(0) }
    println("Phase 14 structured intents, rejection, context routing and mock Ollama checks passed")
}
