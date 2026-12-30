package com.mysuccessai.voice

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

fun main(args: Array<String>) {
    fun result(text: String, score: Double = 1.0): String {
        val words = JSONArray()
        text.split(" ").forEach { words.put(JSONObject().put("conf",score)) }
        return JSONObject().put("text",text).put("result",words).toString()
    }
    val allowed = mapOf("hey success" to WakeAction.WAKE,
        "hey success open assistant" to WakeAction.OPEN,
        "hey success close app" to WakeAction.HOME,
        "hey success go home" to WakeAction.HOME,
        "hey success close you tube" to WakeAction.HOME,
        "hey success close whats app" to WakeAction.HOME,
        "hey success battery level" to WakeAction.BATTERY,
        "hey success what time is it" to WakeAction.TIME,
        "hey success stop listening" to WakeAction.STOP)
    check(WakeRules.detect(result("hey success list controls"))==WakeAction.LABELS)
    check(WakeRules.detect(result("list controls"))==null)
    check(WakeRules.detect(result("list controls"),true)==WakeAction.LABELS)
    check(WakeRules.detect(result("do not tap search"),true)==null)
    check(WakeRules.detect(result("hey success cancel"))==WakeAction.CANCEL)
    allowed.forEach { (s, action) -> check(WakeRules.detect(result(s)) == action) }
    for (s in listOf("hey","success","[unk]","[unk] hey success","hey success open mail",
        "hey success answer call","hey success read messages","hey success call home","hey success volume up"))
        check(WakeRules.detect(result(s)) == null)
    check(WakeRules.detect(result("hey success",0.51)) == null)
    check(WakeRules.detect(result("hey success hey success"))==WakeAction.WAKE)
    for (phrase in listOf("hey success hey","hey success hey success go back","never hey success hey success"))
        check(WakeRules.detect(result(phrase))==null)
    check(WakeRules.detect(result("hey success hey success",0.5))==null)
    check(WakeRules.detect("{}") == null)
    check(WakeRules.greeting(" Hey   Success! "))
    check(WakeRules.greeting("ஹே சக்ஸஸ்"))
    for (s in listOf("hey","success","hey success call Alex","no hey success","Hey Success stop listening"))
        check(!WakeRules.greeting(s))
    check(WakeRules.stop("Stop listening."))
    check(WakeRules.end("End conversation"))
    check(!WakeRules.end("do not end conversation"))
    check(WakeRules.minutes(-1)==15 && WakeRules.minutes(600)==15 && WakeRules.minutes(60)==60)
    check(WakeRules.canContinue(1,true,true,true))
    check(!WakeRules.canContinue(0,true,true,true))
    check(!WakeRules.canContinue(2,false,true,true))
    check(!WakeRules.canContinue(2,true,false,true))
    check(!WakeRules.canContinue(1,true,true,false))
    val gate = SilenceGate()
    var frames = 0
    fun feed(level: Int) = gate.feed(ShortArray(1600) { level.toShort() },1600) { _,_ -> frames++ }
    repeat(30) { feed(0) }
    check(frames==0)
    feed(250)
    check(frames==2)
    repeat(50) { feed(0) }
    check(frames==22)
    val lead=SilenceGate()
    val reused=ShortArray(1600)
    val output=mutableListOf<Short>()
    fun block(level:Int,n:Int=1600) {
        reused.fill(level.toShort())
        lead.feed(reused,n) { data,len -> output.addAll(data.take(len)) }
    }
    for(level in 1..6) block(level)
    block(100)
    check(output==listOf(3,4,5,6,100).flatMap { level -> List(1600){level.toShort()} })
    repeat(20) { block(0) }
    output.clear()
    block(2,37)
    block(100,10)
    check(output==List(37){2.toShort()}+List(10){100.toShort()})
    var heard=false
    SilenceGate(1).feed(ShortArray(1600){45},1600) { _,_ -> heard=true }
    check(heard)
    println("Wake, lock allowlist, silence, stop and follow-up checks passed")
    args.firstOrNull()?.let { path ->
        File(path).readLines().forEach { line ->
            val item = JSONArray(line)
            val phrase = item.getString(0).lowercase()
            check(WakeRules.detect(item.getJSONObject(1).toString()) == allowed[phrase]) { line }
        }
        println("Audio fixtures passed")
    }
}
