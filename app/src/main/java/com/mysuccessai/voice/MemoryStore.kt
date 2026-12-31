package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.time.*
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

// Activity and receiver both access the same store on the main thread.
class MemoryStore(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("personal7",Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "MySuccessPA.memory.v1"
        (keystore.getKey(alias,null) as? SecretKey)?.let { return it }
        check(!prefs.contains("vault") && !prefs.contains("place") && !prefs.contains("documents") && !prefs.contains("goals") && !prefs.contains("business") && !prefs.contains("household") && !prefs.contains("workflows") && !prefs.contains("choices"))
        val spec = KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply { init(spec) }.generateKey()
    }
    fun read(): List<Memory> {
        return unseal("vault")?.let(MemoryRules::decode) ?: emptyList()
    }
    private fun unseal(field:String):String? {
        val data = prefs.getString(field,null) ?: return null
        val bytes = Base64.decode(data,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        return String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)
    }
    private fun seal(field:String,value:String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(cipher.iv.size == 12)
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        check(prefs.edit().putString(field,Base64.encodeToString(data,Base64.NO_WRAP)).commit())
    }
    internal fun readChoices()=PersonalChoices(unseal("choices"))
    internal fun saveChoices(value:PersonalChoices?) {
        if(value==null) check(prefs.edit().remove("choices").commit())
        else seal("choices",value.encode())
    }
    fun workflows()=unseal("workflows")?.let(WorkflowRules::decode) ?: emptyList()
    fun workflows(rows:List<Routine>) {
        if (rows.isEmpty()) check(prefs.edit().remove("workflows").commit())
        else seal("workflows",WorkflowRules.encode(rows))
    }
    fun household()=unseal("household")?.let(LifeRules::decode) ?: Household()
    fun household(h:Household) {
        if(h==Household()) check(prefs.edit().remove("household").commit())
        else seal("household",LifeRules.encode(h))
        set(83,h.alarm)
        if(h.bills.none { !it.paid && it.warned }) notices.cancel(83)
    }
    fun business()=unseal("business")?.let(BusinessRules::decode) ?: Book()
    fun business(book:Book) {
        if(book.clients.isEmpty() && book.sales.isEmpty()) check(prefs.edit().remove("business").commit())
        else seal("business",BusinessRules.encode(book))
        set(81,book.alarm)
        if (book.sales.none { it.followSent || (it.dueSent && it.balance>0) }) notices.cancel(81)
    }
    fun goals()=unseal("goals")?.let(GoalRules::decode) ?: emptyList()
    fun goals(rows:List<Goal>) {
        if (rows.isEmpty()) check(prefs.edit().remove("goals").commit())
        else seal("goals",GoalRules.encode(rows))
        set(80,rows.mapNotNull { it.alarm }.minOrNull())
        if (rows.none { !it.closed && it.notified }) notices.cancel(80)
    }
    fun documents():List<Memory> = unseal("documents")?.let(MemoryRules::decode) ?: emptyList()
    fun documents(rows:List<Memory>) {
        if (rows.isEmpty()) check(prefs.edit().remove("documents").commit())
        else seal("documents",MemoryRules.encode(rows))
    }
    fun rememberPlace(lat:Double,lon:Double) = seal("place","$lat,$lon")
    fun place() = unseal("place")?.split(",")?.map(String::toDouble)
    fun write(rows: List<Memory>) {
        if (rows.isEmpty()) check(prefs.edit().remove("vault").commit())
        else seal("vault",MemoryRules.encode(rows))
        if (rows.none { it.next(LocalDateTime.now())?.let { date -> date <= LocalDateTime.now() } == true }) notices.cancel(71)
        scheduleTasks(rows)
    }
    val routines = mapOf(72 to "Morning plan",73 to "Evening review",74 to "New requests",
        75 to "Workday follow-ups",76 to "Weekly review",77 to "Bluetooth audio",
        78 to "Saved area",79 to "Meeting preparation")
    val times = mapOf(72 to 7,73 to 20,75 to 10,76 to 17)
    fun businessReport(on:Boolean,time:LocalTime?=null) {
        configure(82,on,time)
        scheduleReport()
    }
    private fun scheduleReport() {
        set(82,if(enabled(82)) PlannerRules.next(LocalDateTime.now(),time(82),false) else null)
    }
    fun time(id:Int):LocalTime = LocalTime.ofSecondOfDay(prefs.getInt("time$id",(times[id] ?: 19)*60)*60L)
    fun enabled(id:Int) = prefs.getBoolean("on$id",id in 72..73 && prefs.getBoolean("daily",false))
    fun configure(id:Int,on:Boolean,time:LocalTime?=null) {
        val change=prefs.edit().putBoolean("on$id",on)
        if (time!=null) change.putInt("time$id",time.hour*60+time.minute)
        if (id==78 && !on) change.remove("place")
        if (!on) { change.remove("last$id"); notices.cancel(id) }
        change.apply()
        if (id in times) scheduleBriefings(id)
    }
    var daily:Boolean
        get() = enabled(72) && enabled(73)
        set(value) { configure(72,value); configure(73,value) }
    fun clearRoutines() {
        for (id in routines.keys) configure(id,false)
        configureFocus(emptySet())
    }
    private val alarms get() = ctx.getSystemService(AlarmManager::class.java)
    private val notices get() = ctx.getSystemService(NotificationManager::class.java)
    fun notificationsReady(): Boolean {
        notices.createNotificationChannel(NotificationChannel("memory7","Personal reminders",NotificationManager.IMPORTANCE_DEFAULT))
        return notices.areNotificationsEnabled() && notices.getNotificationChannel("memory7").importance != NotificationManager.IMPORTANCE_NONE
    }
    private fun set(id: Int, time: LocalDateTime?) {
        val intent = Intent(ctx,MemoryAlarm::class.java).setAction("personal.$id")
        val op = PendingIntent.getBroadcast(ctx,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (time == null) { alarms.cancel(op); if (id != 71 && id != 81 && id != 83) notices.cancel(id); return }
        val at = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(at,System.currentTimeMillis()+1000),op)
    }
    internal fun focus()=Focus.entries.filter { prefs.getBoolean("focus."+it.name,false) }.toSet()
    internal fun configureFocus(selected:Set<Focus>) {
        val edit=prefs.edit().putBoolean("on84",selected.isNotEmpty())
        for(key in Focus.entries) edit.putBoolean("focus."+key.name,key in selected)
        edit.apply()
        notices.cancel(84)
        scheduleFocus()
    }
    private fun scheduleFocus() {
        set(84,if(enabled(84)) ProactiveRules.next(LocalDateTime.now()) else null)
    }
    private fun checkFocus(now:LocalDateTime) {
        scheduleFocus()
        if(!enabled(84) || !ProactiveRules.daytime(now) || !notificationsReady()) return
        val day=now.toLocalDate().toEpochDay()
        val enabled=focus()
        val seen=enabled.filter { prefs.getLong("shown."+it.name,-1)==day }.toSet()
        val available=Recommendations.collect(ctx,this,now,enabled-seen)
        val fresh=ProactiveRules.fresh(now,available.keys,enabled,seen)
        if(fresh.isEmpty()) return
        notifyReview(84)
        val edit=prefs.edit()
        for(key in fresh) edit.putLong("shown."+key.name,day)
        edit.apply()
    }
    fun schedule() {
        scheduleFocus()
        scheduleBriefings()
        scheduleTasks(read())
        set(80,goals().mapNotNull { it.alarm }.minOrNull())
        scheduleReport()
        set(81,business().alarm)
        set(83,household().alarm)
    }
    private fun scheduleTasks(rows: List<Memory>) {
        val now = LocalDateTime.now()
        set(71,rows.mapNotNull { it.alarm(now) }.minOrNull())
    }
    private fun scheduleBriefings(only: Int? = null) {
        val now = LocalDateTime.now()
        for (id in times.keys) {
            if (only != null && id != only) continue
            set(id,if (enabled(id)) PlannerRules.next(now,time(id),id==75,id==76) else null)
        }
    }
    // Only notification launches created by this installation may start spoken briefings.
    fun accepts(intent: Intent): Boolean {
        val expected = prefs.getString("launch",null) ?: return false
        return intent.getStringExtra("launch") == expected
    }
    fun fire(id: Int) {
        val now = LocalDateTime.now()
        if (id==84) return checkFocus(now)
        if (id==83) {
            val old=household()
            val updated=old.fire(now)
            household(updated)
            if (old==updated) return
        } else if (id==82) {
            if (!enabled(82)) return
            scheduleReport()
        } else if (id==81) {
            val before=business()
            val next=before.fire(now)
            business(next)
            if (next==before) return
        } else if (id==80) {
            val old=goals()
            val next=old.map { if(it.alarm?.let { d -> d<=now }==true) it.copy(notified=true).log("Review due") else it }
            goals(next)
            if (next==old) return
        } else if (id == 71) {
            val rows = read()
            val updated = rows.map { row ->
                val at = row.alarm(now)
                if (at != null && at <= now) row.copy(notified=at) else row
            }
            if (rows == updated) { scheduleTasks(rows); return }
            write(updated)
        } else {
            if (!enabled(id)) return
            scheduleBriefings(id)
        }
        notifyReview(id)
    }
    fun notifyReview(id:Int) {
        if (id!=71 && id!=80 && id!=81 && id!=83 && !enabled(id)) return
        if (!notificationsReady()) return
        if (id==74 || id in 77..79) {
            val now=System.currentTimeMillis()
            val interval=if (id==74) 900000L else 3600000L
            if (now-prefs.getLong("last$id",0) in 0 until interval) return
            prefs.edit().putLong("last$id",now).apply()
        }
        val title = if(id==84) "Follow-ups to review" else if (id in times) routines.getValue(id) else "Personal reminder"
        val launchId = prefs.getString("launch",null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("launch",it).apply()
        }
        val launch = Intent(ctx,MainActivity::class.java).putExtra("launch",launchId).setData(Uri.parse("pa:memory/$id"))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(ctx,id,launch,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notices.notify(id,Notification.Builder(ctx,"memory7").setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(title).setContentText("Open MySuccess PA to review.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pending).build())
    }
}

class MemoryAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val store = MemoryStore(context)
        runCatching {
            when (intent.action) {
                "personal.84" -> store.fire(84)
                "personal.83" -> store.fire(83)
                "personal.81" -> store.fire(81)
                "personal.82" -> store.fire(82)
                "personal.80" -> store.fire(80)
                "personal.71" -> store.fire(71)
                "personal.72" -> store.fire(72)
                "personal.73" -> store.fire(73)
                "personal.75" -> store.fire(75)
                "personal.76" -> store.fire(76)
                else -> store.schedule()
            }
        }.onFailure { android.util.Log.w("MySuccessPA","Reminder scheduling unavailable") }
    }
}
