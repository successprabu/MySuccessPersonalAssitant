package com.mysuccessai.voice

object ContactMatch {
    private val separators = Regex("[^\\p{L}\\p{M}0-9]+")
    private val double = Regex("(.)\\1+")
    private fun key(s: String) = s.lowercase().replace(separators," ").trim()
    private fun sound(s: String) = s.replace("bh","b").replace("ph","f")
        .replace("cy","si").replace("y","i").replace("sh","s").replace("th","t")
        .replace(double,"$1")

    private fun similarity(a: String,b: String): Double {
        val n = maxOf(a.length,b.length)
        if (n == 0 || n > 80 || kotlin.math.abs(a.length-b.length)>n*0.35) return 0.0
        val d = IntArray(b.length+1) { it }
        for (i in a.indices) {
            var diag = d[0]
            d[0] = i+1
            for (j in b.indices) {
                val old = d[j+1]
                d[j+1] = minOf(old+1,d[j]+1,diag+if (a[i]==b[j]) 0 else 1)
                diag = old
            }
        }
        return 1.0-d.last().toDouble()/n
    }

    fun candidates(names: List<String>, contacts: List<Pair<String,String>>): List<Pair<String,String>> {
        val queries = names.take(8).map(::key).filter { it.length in 3..64 && it.any(Char::isLetter) }
            .distinct().map { it to sound(it) }
        if (queries.isEmpty()) return emptyList()
        val ranked = contacts.mapNotNull { row ->
            val name = key(row.first)
            if (name.length !in 3..80) return@mapNotNull null
            val phonetic = sound(name)
            val score = queries.maxOf { (q,p) ->
                when {
                    name == q -> 1.0
                    name.startsWith("$q ") -> .92
                    q.length < 4 -> 0.0
                    // Short spoken first names can lose one consonant. Only suggest for review.
                    ' ' !in q && p.length>=4 && similarity(p,phonetic.substringBefore(' '))>=.80 -> .82
                    else -> maxOf(similarity(q,name),similarity(p,phonetic)*.97)
                }
            }
            if (score >= .79) row to score else null
        }.sortedByDescending { it.second }
        val best = ranked.firstOrNull()?.second ?: return emptyList()
        return ranked.takeWhile { it.second >= best-.10 }.take(4).map { it.first }
    }

    fun selection(input: String,size: Int): Int? {
        val s = input.lowercase().trim().trimEnd('.',',','!','?')
        val index = when(s) {
            "yes","yes call","yes please","confirm","ஆம்","ஆமாம்","சரி","aama" -> if (size==1) 0 else -1
            "1","first","one","first one","ஒன்று","முதல்" -> 0
            "2","second","two","second one","இரண்டு" -> 1
            "3","third","three","third one","மூன்று" -> 2
            else -> -1
        }
        return index.takeIf { size in 1..3 && it in 0 until size }
    }
}
