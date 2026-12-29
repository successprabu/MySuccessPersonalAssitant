package com.mysuccessai.voice

import org.json.JSONArray
import org.json.JSONObject

fun main() {
    val actions=mapOf("set volume to 25 percent" to Op.VOLUME, "reduce media volume to 20%" to Op.VOLUME,
        "Brightness 50%" to Op.BRIGHTNESS, "screen brightness 75 percent" to Op.BRIGHTNESS,
        "turn on auto brightness" to Op.AUTO, "go back" to Op.BACK,"go home" to Op.HOME,
        "open recent apps" to Op.RECENTS, "pause the music" to Op.PAUSE, "next song" to Op.NEXT,
        "previous track" to Op.PREVIOUS,"அடுத்த பாடல்" to Op.NEXT, "open bluetooth settings" to Op.BLUETOOTH,
        "navigate to Chennai" to Op.MAP,"open google maps and navigate to Karaikudi" to Op.MAP)
    for ((s,op) in actions) check(DeviceRules.parse(s)?.op==op) { s }
    check(DeviceRules.parse("brightness 0%")==null)
    check(DeviceRules.parse("volume 150 percent")==null)
    check(DeviceRules.parse("don't pause music")==null)
    check(DeviceRules.labelKey("Google Maps")==DeviceRules.labelKey("google maps"))
    check(DeviceRules.appName("switch to Spotify")=="spotify")
    check(DeviceRules.screen("tap search")==DeviceAction(Op.TAP,"search"))
    check(DeviceRules.screen("search for Chennai hotels")==DeviceAction(Op.SEARCH,"Chennai hotels"))
    for (bad in listOf("tap pay","tap delete","tap send","tap allow","search for OTP 123456","call mom","open app","scroll down and tap send","volume 90%"))
        check(DeviceRules.screen(bad)==null) { bad }
    fun detected(phrase:String):WakeAction? {
        val words=JSONArray()
        phrase.split(" ").forEach { words.put(JSONObject().put("conf",.91)) }
        return WakeRules.detect(JSONObject().put("text",phrase).put("result",words).toString())
    }
    check(detected("hey success do not go back")==null)
    check(detected("hey success control")==WakeAction.CONTROL)
    check(detected("hey success next track")==WakeAction.NEXT)
    check(detected("hey success scroll down")==WakeAction.DOWN)
    check(detected("hey success go back")==WakeAction.BACK)
    check(detected("hey success tap search")==WakeAction.SEARCH)
    check(detected("hey success tap send")==null)
    println("Phase 15 device commands, wake shortcuts, search restrictions and negative cases passed")
}
