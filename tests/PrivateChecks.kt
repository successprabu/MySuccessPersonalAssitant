package com.mysuccessai.voice

fun main() {
    check(PrivateRules.compare("Call Alex Lee","call alex").contains("Missing · lee"))
    check(PrivateRules.compare("Go go","go").contains("1/2"))
    check(PrivateRules.question("Ask offline again what time") == LocalQuestion("again","what time"))
    check(PrivateRules.question("Ask my files payment date") == LocalQuestion("files","payment date"))
    check(PrivateRules.question("ask my notes favourite film")?.scope=="notes")
    check(PrivateRules.question("கோப்பில் தேடு கூட்டம்")?.scope=="files")
    check(PrivateRules.question("Call Alex")==null)
    check(PrivateRules.mixed("Mercy Prabu ku call pannunga")=="call Mercy Prabu")
    check(PrivateRules.mixed("வாட்ஸ்அப் ஓபன் பண்ணு")=="open வாட்ஸ்அப்")
    check(PrivateRules.mixed("Wi-Fi settings open pannu")=="open Wi-Fi settings")
    check(PrivateRules.mixed("YouTube open pannu")=="open YouTube")
    for (s in listOf("don't call Alex","do not open camera","message Alex call pannu","ask my notes call pannu"))
        check(PrivateRules.mixed(s)==s)
    val texts=PrivateRules.passages("One","a ".repeat(215)+"Chennai meeting Tuesday at noon. "+"b ".repeat(400))+
        PrivateRules.passages("Two","Tomorrow in Mumbai. கூட்டம் புதன்.")
    check(PrivateRules.rank("Chennai meeting",texts).first().text.contains("Tuesday"))
    check(PrivateRules.rank("கூட்டம்",texts).single().source.startsWith("Two"))
    check(PrivateRules.rank("unrelated",texts).isEmpty())
    check(PrivateRules.rank("what is the",texts).isEmpty())
    val prompt=PrivateRules.prompt("Where?",texts.take(1),"",false)
    check("Mumbai" !in prompt && "[1]" in prompt)
    println("Local routing, Tamil, Tanglish, negation, ranked retrieval and prompt scope passed")
}
