package com.mysuccessai.voice

fun main() {
    check(summaryCounts("Completed" to 0, "Missed alerts today" to 0).isEmpty())
    check(summaryCounts("Open tasks" to 0, "Completed" to 10, "Mail" to 0) == "Completed: 10")
    check(summaryCounts("Open tasks" to 1, "Completed" to 0, "Follow-ups" to 2) == "Open tasks: 1 • Follow-ups: 2")
    check(summaryCounts("நிலுவை பணிகள்" to 3, "முடித்தவை" to 0) == "நிலுவை பணிகள்: 3")
    check(menuCount("My day",0," overdue") == "My day")
    check(menuCount("My day",2," overdue") == "My day  ·  2 overdue")
    println("Summary checks passed")
}
