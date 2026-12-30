package com.mysuccessai.voice

import org.json.JSONArray

/** Newest first. No numbers, recordings or message contents. */
internal class PersonalChoices(encoded:String?=null) {
    private val rows=mutableListOf<Pair<String,String>>()
    init {
        val input=JSONArray(encoded ?: "[]")
        repeat(minOf(input.length(),60)) {
            val row=input.getJSONArray(it)
            rows.add(row.getString(0) to row.getString(1))
        }
    }
    fun add(heard:String,name:String) {
        if(heard.length>80 || name.length>80 || name.isBlank()) return
        rows.add(0,heard.trim().lowercase() to name)
        if(rows.size>60) rows.removeAt(60)
    }
    fun encode()=JSONArray().apply {
        rows.forEach { put(JSONArray().put(it.first).put(it.second)) }
    }.toString()
    fun tools(exclude:List<String>)=rows.filter { it.first.isEmpty() && it.second !in exclude }
        .groupingBy { it.second }.eachCount().filterValues { it>=2 }.maxByOrNull { it.value }?.key
    fun frequent()=rows.filter { it.first.isNotEmpty() }.groupingBy { it.second }.eachCount()
        .entries.sortedByDescending { it.value }.take(8).map { it.key }
    fun rank(input:String,choices:List<Pair<String,String>>):List<Pair<String,String>> {
        val key=input.trim().lowercase()
        val names=frequent()
        return choices.sortedByDescending { (name,_) ->
            when {
                name.trim().equals(key,true) -> 10000
                else -> 10*rows.count { it.first==key && it.second==name }+
                    (names.indexOf(name).takeIf { it>=0 }?.let { 8-it } ?: 0)
            }
        }
    }
}
