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
    check(WakeRules.detect("{}") == null)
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
    check(frames==17)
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
