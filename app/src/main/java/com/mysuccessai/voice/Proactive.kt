package com.mysuccessai.voice

import android.app.*
import android.content.Context
import android.view.WindowManager
import android.widget.Toast
import java.time.LocalDateTime

internal object Recommendations {
    fun collect(ctx:Context,store:MemoryStore,now:LocalDateTime,include:Set<Focus>):Map<Focus,List<String>> {
        val result=linkedMapOf<Focus,List<String>>()
        val clock=System.currentTimeMillis()
        fun add(key:Focus,source:()->List<String>) {
            if(key in include) runCatching(source).getOrNull()?.takeIf { it.isNotEmpty() }?.let { result[key]=it }
        }
        val rows by lazy { store.read() }
        add(Focus.CALLS) {
            val localName=MainActivity::class.java.name.removePrefix(ctx.packageName+".")
            val frequent=if(ctx.getSharedPreferences(localName,0).getBoolean("learnChoices",false))
                runCatching { store.readChoices().frequent() }.getOrDefault(emptyList()) else emptyList()
            ProactiveRules.callers(CallStore(ctx).rows(),frequent).map { "Review missed calls · "+it }
        }
        add(Focus.MESSAGES) {
            if(!CallListener.connected || !MessageFeed.prefs(ctx).getBoolean("enabled",false)) emptyList()
            else MessageFeed.rows(InboxView.ALL).filter {
                ProactiveRules.waiting(clock-it.time,it.important,it.reviewed,it.dismissed)
            }.sortedByDescending { it.important }.map { it.source+" · "+it.title }.distinct()
        }
        add(Focus.DATES) { ProactiveRules.occasions(rows,now).map { it.description(now) } }
        add(Focus.WORK) {
            val tasks=ProactiveRules.work(rows,now).map { it.description(now) }
            val mail=if(MailStore.prefs(ctx).getBoolean("enabled",false)) MailStore.rows().filter {
                !it.reviewed && !it.dismissed && OfficeRules.priority(it.title+" "+it.body) &&
                    !OfficeRules.sensitive(it.title+" "+it.body)
            }.map { "Priority mail · "+it.title } else emptyList()
            tasks+mail
        }
        return result
    }
}

internal class Proactive(private val host:MainActivity,private val personal:Personal,
                       private val open:(Focus)->Unit,private val meeting:()->Unit) {
    private val store=MemoryStore(host)
    private fun ready()= !host.isFinishing && !host.isDestroyed &&
        !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun dialog(title:String)=AlertDialog.Builder(host).setTitle(title).setNegativeButton("Close",null)
    private fun show(builder:AlertDialog.Builder) {
        if(!ready()) return
        builder.create().also { it.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE); it.show() }
    }
    fun menu() {
        if(!ready()) return
        fun state(id:Int)=if(store.enabled(id)) store.time(id).toString() else "Off"
        val alertState=if(store.focus().isEmpty()) "Off" else "On"
        show(dialog("Proactive secretary").setItems(arrayOf("Review now","Follow-up alerts · $alertState",
            "Morning briefing · "+state(72),"Evening review · "+state(73),
            "Meeting preparation · "+if(store.enabled(79)) "On" else "Off",
            "Prepare for next meeting","All routines")) { _,i ->
            if(ready()) when(i) {
                0 -> review()
                1 -> settings()
                2 -> personal.routines(72)
                3 -> personal.routines(73)
                4 -> personal.routines(79)
                5 -> meeting()
                6 -> personal.routines()
            }
        })
    }
    private fun settings() {
        val selection=store.focus().toMutableSet()
        val categories=Focus.entries
        show(dialog("Follow-up alerts").setMultiChoiceItems(categories.map { it.title }.toTypedArray(),
            BooleanArray(categories.size) { categories[it] in selection }) { _,i,on ->
            if(on) selection.add(categories[i]) else selection.remove(categories[i])
        }.setNeutralButton("About") { _,_ ->
            show(dialog("Private alerts").setMessage("Hourly checks from 8 AM through 8 PM. One alert per category per day, combined when possible. Messages need active previews. Important messages wait 15 minutes, others one hour. PA cannot verify replies or callbacks elsewhere. Android may delay alerts. Uncheck all and save to stop."))
        }.setPositiveButton("Save") { _,_ ->
            if(ready()) {
                runCatching {
                    store.configureFocus(selection)
                    if(selection.isNotEmpty()) personal.permission()
                    Toast.makeText(host,if(selection.isEmpty()) "Alerts off" else "Saved · Daytime checks only",Toast.LENGTH_LONG).show()
                }.onFailure { Toast.makeText(host,"Check alert permissions.",Toast.LENGTH_LONG).show() }
            }
        })
    }
    fun review(automatic:Boolean=false) {
        if(!ready()) return
        val data=Recommendations.collect(host,store,LocalDateTime.now(),if(automatic) store.focus() else Focus.entries.toSet())
        val buttons=data.keys.toList()
        val dialog=dialog("Today’s follow-ups")
        if(buttons.isEmpty()) dialog.setMessage("No matching items available. Check Inbox preview access and saved tasks. PA cannot verify replies or callbacks made elsewhere.")
        else dialog.setItems(buttons.map { key ->
            val rows=data.getValue(key)
            key.title+" · "+rows.size+"\n"+rows.take(2).joinToString("\n") { it.take(85) }
        }.toTypedArray()) { _,i -> if(ready()) open(buttons[i]) }
        show(dialog.setNeutralButton("Alerts") { _,_-> if(ready()) settings() })
    }
}
