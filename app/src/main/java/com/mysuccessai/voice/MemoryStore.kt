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
        check(!prefs.contains("vault"))
        val spec = KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply { init(spec) }.generateKey()
    }
    fun read(): List<Memory> {
        val data = prefs.getString("vault",null) ?: return emptyList()
        val bytes = Base64.decode(data,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        return MemoryRules.decode(String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8))
    }
    fun write(rows: List<Memory>) {
        if (rows.isEmpty()) {
            check(prefs.edit().remove("vault").commit())
        } else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,key())
            check(cipher.iv.size == 12)
            val data = cipher.iv + cipher.doFinal(MemoryRules.encode(rows).toByteArray())
            check(prefs.edit().putString("vault",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
        }
        if (rows.none { it.next(LocalDateTime.now())?.let { date -> date <= LocalDateTime.now() } == true }) notices.cancel(71)
        scheduleTasks(rows)
    }
    var daily: Boolean
        get() = prefs.getBoolean("daily",false)
        set(enabled) {
            prefs.edit().putBoolean("daily",enabled).apply()
            scheduleBriefings()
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
        if (time == null) { alarms.cancel(op); if (id != 71) notices.cancel(id); return }
        val at = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(at,System.currentTimeMillis()+1000),op)
    }
    fun schedule() {
        scheduleBriefings()
        scheduleTasks(read())
    }
    private fun scheduleTasks(rows: List<Memory>) {
        val now = LocalDateTime.now()
        set(71,rows.mapNotNull { it.alarm(now) }.minOrNull())
    }
    private fun scheduleBriefings(only: Int? = null) {
        val now = LocalDateTime.now()
        for ((id,hour) in listOf(72 to 7,73 to 20)) {
            if (only != null && id != only) continue
            val time = now.toLocalDate().atTime(hour,0)
            set(id,if (!daily) null else if (time > now) time else time.plusDays(1))
        }
    }
    // Only notification launches created by this installation may start spoken briefings.
    fun accepts(intent: Intent): Boolean {
        val expected = prefs.getString("launch",null) ?: return false
        return intent.getStringExtra("launch") == expected
    }
    fun fire(id: Int) {
        val now = LocalDateTime.now()
        if (id == 71) {
            val rows = read()
            val updated = rows.map { row ->
                val at = row.alarm(now)
                if (at != null && at <= now) row.copy(notified=at) else row
            }
            if (rows == updated) { scheduleTasks(rows); return }
            write(updated)
        } else {
            if (!daily) return
            scheduleBriefings(id)
        }
        if (!notificationsReady()) return
        val title = when(id) {
            72 -> "Morning briefing"
            73 -> "Evening briefing"
            else -> "Personal reminder"
        }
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
                "personal.71" -> store.fire(71)
                "personal.72" -> store.fire(72)
                "personal.73" -> store.fire(73)
                else -> store.schedule()
            }
        }.onFailure { android.util.Log.w("MySuccessPA","Reminder scheduling unavailable") }
    }
}
