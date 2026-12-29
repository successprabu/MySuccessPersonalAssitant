package com.mysuccessai.voice

fun main() {
    val alex = "Alex Prabu" to "2025550101"
    val alex2 = "Alex Prabu" to "2025550102"
    val sam = "Sam Patil" to "2025550103"
    val contacts = listOf(alex,sam)
    check(ContactMatch.candidates(listOf("aleks prabhu"),contacts)==listOf(alex))
    check(ContactMatch.candidates(listOf("unrelated","sam patil"),contacts)==listOf(sam))
    check(ContactMatch.candidates(listOf("Alex"),contacts+alex2).size==2)
    check(ContactMatch.candidates(listOf("John"),contacts).isEmpty())
    check(ContactMatch.candidates(listOf("112"),contacts).isEmpty())
    check(ContactMatch.selection("Yes.",1)==0)
    check(ContactMatch.selection("ஆமாம்",1)==0)
    check(ContactMatch.selection("yes",2)==null)
    check(ContactMatch.selection("second",2)==1)
    check(ContactMatch.selection("மூன்று",3)==2)
    for (v in listOf("no","yes no","cancel","call again","இல்லை","")) check(ContactMatch.selection(v,1)==null)
    check(ContactMatch.selection("one",4)==null)
    check(NaturalLanguage.normalize("connect me to Alex")=="call alex")
    check(NaturalLanguage.normalize("Alex ku call pannunga")=="call alex")
    check(NaturalLanguage.normalize("அம்மாக்கு கால் பண்ணு")=="call அம்மா")
    println("Phonetic matching, alternatives, ambiguity, voice confirmation and mixed commands passed")
}
