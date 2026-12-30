package com.mysuccessai.voice

fun main() {
    val history=PersonalChoices()
    val rows=listOf("Alex B" to "one","Alex A" to "two","Alex" to "three")
    history.add("alex","Alex A")
    history.add("","today")
    check(history.tools(emptyList())==null)
    history.add("","today")
    val copy=PersonalChoices(history.encode())
    check(copy.rank("Alex",rows)==listOf(rows[2],rows[1],rows[0]))
    check(copy.rank("alex",rows.take(1))==rows.take(1))
    check(copy.tools(listOf("flows"))=="today")
    check(copy.tools(listOf("today"))==null)
    check(copy.frequent()==listOf("Alex A"))
    repeat(60) { copy.add("","flows") }
    check(copy.frequent().isEmpty())
    println("Personal choices checks passed")
}
