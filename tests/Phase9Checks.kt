package com.mysuccessai.voice

fun main() {
    for (level in -1..100) {
        check(!SessionPolicy.lowBattery(level,true))
        check(SessionPolicy.lowBattery(level,false) == (level in 0..15))
    }
    check(!SessionPolicy.expired(-1,900000))
    check(!SessionPolicy.expired(100,300099))
    check(SessionPolicy.expired(100,300100))
    check(SessionPolicy.remaining(60001,0)==2L)
    check(SessionPolicy.remaining(60001,60002)==0L)
    val polls = AudioPoll()
    val times = 0L until 60000 step 100
    check(times.count(polls::route)==30)
    check(times.count(polls::mode)==150)
    fun passes(profile:Int, amplitude: Short): Boolean {
        var passed = false
        val gate = SilenceGate(profile)
        val frame = ShortArray(1600) { amplitude }
        for (count in listOf(-1,0,1601)) gate.feed(frame,count) { _,_ -> error("invalid frame") }
        gate.feed(frame,1600) { _,_ -> passed = true }
        return passed
    }
    check(passes(1,65) && !passes(0,65))
    check(passes(0,100) && !passes(2,100))
    check(passes(2,170))
    check(WakeRules.detect("invalid")==null)
    check(WakeRules.detect("""{"text":"hey success","result":[{},null]}""")==null)
    check(NaturalLanguage.normalize("Hey Success,  please open the YouTube app!")=="open youtube")
    check(NaturalLanguage.normalize("What’s the time?")=="what time is it")
    check(NaturalLanguage.normalize("இப்ப மணி என்ன")=="மணி என்ன")
    check(NaturalLanguage.normalize("don't open the camera app")!="open camera")
    println("Phase 9 checks passed")
}
