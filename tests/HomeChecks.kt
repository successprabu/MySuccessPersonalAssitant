package com.mysuccessai.voice

fun main() {
    check(HomeProfile.pins(null,null)==listOf("today","flows"))
    check(HomeProfile.pins("life","life")==listOf("life","today"))
    check(HomeProfile.pins("obsolete","desk")==listOf("desk","today"))
    check(HomeProfile.pins("business","memory")==listOf("business","memory"))
    check(HomeProfile.greeting(11,false,"  Alex ")=="Good morning, Alex")
    check(HomeProfile.greeting(12,false," ")=="Good afternoon")
    check(HomeProfile.greeting(17,false,null)=="Good evening")
    check(HomeProfile.greeting(19,true,"அருள்")=="வணக்கம், அருள்")
    println("Home checks passed")
}
