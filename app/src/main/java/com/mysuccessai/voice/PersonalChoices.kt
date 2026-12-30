package com.mysuccessai.voice

import org.json.JSONArray
import java.time.LocalDateTime

/** Bounded encrypted choices. The first two columns remain compatible with 3.9. */
internal class PersonalChoices(encoded:String?=null) {
    data class Entry(val heard:String,val name:String,val kind:String,val method:String="",
                     val day:Long=0,val period:String="") {
        val key get()=kind+"|"+(if(kind=="app") method else name)
    }
    private val rows=mutableListOf<Entry>()
    init {
        val input=JSONArray(encoded ?: "[]")
        repeat(minOf(input.length(),60)) {
            val row=input.getJSONArray(it)
            val heard=row.getString(0)
            rows.add(Entry(heard,row.getString(1),row.optString(2,if(heard.isBlank()) "tool" else "person"),
                row.optString(3,""),row.optLong(4,0),row.optString(5,"")))
        }
    }
    companion object {
        fun period(hour:Int)=when(hour) {
            in 5..11 -> "Morning"
            in 12..16 -> "Afternoon"
            in 17..21 -> "Evening"
            else -> "Night"
        }
    }
    fun add(heard:String,name:String,method:String="",now:LocalDateTime?=null,app:Boolean=false) {
        if(heard.length>80 || name.length>80 || name.isBlank() || heard.isNotEmpty() && heard.isBlank()) return
        val kind=if(app) "app" else if(heard.isEmpty()) "tool" else "person"
        if(kind=="person" && (heard.any(Char::isDigit) || name.any(Char::isDigit))) return
        if(app && (now==null || method.isBlank())) return
        rows.add(0,Entry(heard.trim().lowercase(),name,kind,if(now==null) "" else method,
            now?.toLocalDate()?.toEpochDay() ?: 0,now?.let { period(it.hour) }.orEmpty()))
        if(rows.size>60) rows.removeAt(60)
    }
    fun encode()=JSONArray().apply {
        rows.forEach { put(JSONArray().put(it.heard).put(it.name).put(it.kind).put(it.method).put(it.day).put(it.period)) }
    }.toString()
    fun entries()=rows.distinctBy { it.key }
    fun forget(entry:Entry) { rows.removeAll { it.key==entry.key } }
    fun count(entry:Entry)=rows.count { it.key==entry.key }
    fun corrections(entry:Entry)=rows.filter { it.key==entry.key && it.kind=="person" && !it.heard.equals(it.name,true) }
        .map { it.heard }.distinct()
    fun preferred(name:String):String? {
        val counts=rows.filter { it.kind=="person" && it.name.equals(name,true) && it.method.isNotEmpty() }
            .groupingBy { it.method }.eachCount()
        val best=counts.values.maxOrNull() ?: return null
        return counts.keys.singleOrNull { best>=2 && counts[it]==best }
    }
    fun routine(now:LocalDateTime,exclude:List<String>):Entry? {
        val day=now.toLocalDate().toEpochDay()
        return rows.filter { it.kind in setOf("tool","app") && it.period==period(now.hour) &&
            day-it.day in 0L..29 && !(it.kind=="tool" && it.name in exclude) }
            .groupBy { it.key }.values.map { it.first() to it.map { row->row.day }.distinct().size }
            .filter { it.second>=2 }.maxByOrNull { it.second }?.first
    }
    fun frequentApp()=rows.filter { it.kind=="app" }.groupBy { it.key }.values
        .filter { it.size>=2 }.maxByOrNull { it.size }?.first()
    fun tools(exclude:List<String>)=rows.filter { it.kind=="tool" && it.name !in exclude }
        .groupingBy { it.name }.eachCount().filterValues { it>=2 }.maxByOrNull { it.value }?.key
    fun frequent()=rows.filter { it.kind=="person" }.groupingBy { it.name }.eachCount()
        .entries.sortedByDescending { it.value }.take(8).map { it.key }
    fun rank(input:String,choices:List<Pair<String,String>>):List<Pair<String,String>> {
        val key=input.trim().lowercase()
        val names=frequent()
        return choices.sortedByDescending { (name,_) ->
            when {
                name.trim().equals(key,true) -> 10000
                else -> 10*rows.count { it.kind=="person" && it.heard==key && it.name==name }+
                    (names.indexOf(name).takeIf { it>=0 }?.let { 8-it } ?: 0)
            }
        }
    }
}
