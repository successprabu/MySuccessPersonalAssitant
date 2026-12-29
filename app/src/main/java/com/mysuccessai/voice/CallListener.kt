package com.mysuccessai.voice

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import org.json.JSONArray
import java.util.Locale

class CallStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("call_alerts",Context.MODE_PRIVATE)
    var announce: Boolean
        get() = prefs.getBoolean("announce",false)
        set(value) { prefs.edit().putBoolean("announce",value).apply() }
    var tamil: Boolean
        get() = prefs.getBoolean("tamil",false)
        set(value) { prefs.edit().putBoolean("tamil",value).apply() }

    fun rows(): List<CallAlert> {
        val array = JSONArray(prefs.getString("rows","[]") ?: "[]")
        return CallRules.today(List(array.length()) {
            val a = array.getJSONArray(it)
            CallAlert(a.getLong(0),a.getString(1),a.getBoolean(2))
        },System.currentTimeMillis())
    }
    fun record(item: CallAlert) {
        val array = JSONArray()
        (listOf(item) + rows()).take(200).forEach {
            array.put(JSONArray().put(it.time).put(it.name).put(it.missed))
        }
        prefs.edit().putString("rows",array.toString()).apply()
    }
    fun clear() { prefs.edit().remove("rows").apply() }
}

class CallListener : NotificationListenerService() {
    companion object {
        var connected = false
            private set
        private var ringingKey: String? = null
        private var controls = emptyMap<CallTask,PendingIntent>()
        fun perform(task: CallTask): Boolean {
            val action = controls[task] ?: return false
            controls = emptyMap()
            return runCatching { action.send() }.isSuccess
        }
    }
    private val store by lazy { CallStore(this) }
    private val seen = mutableMapOf<String,Pair<String,Boolean>>()
    private var speaker: TextToSpeech? = null

    override fun onListenerConnected() { connected = true }
    override fun onListenerDisconnected() { disconnect() }
    override fun onDestroy() { disconnect(); super.onDestroy() }
    private fun disconnect() {
        MailStore.clear()
        MessageFeed.clear()
        connected = false
        seen.clear()
        stopRinging()
    }
    private fun stopRinging() {
        ringingKey = null
        controls = emptyMap()
        speaker?.shutdown()
        speaker = null
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        MailStore.remove(sbn.key)
        MessageFeed.remove(sbn.key)
        seen.remove(sbn.key)
        if (ringingKey == sbn.key) stopRinging()
    }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (connected && sbn.packageName == OfficeRules.GMAIL) {
            runCatching { MailStore.posted(this,sbn); Suggestions.alert(this,sbn.key) }
            return
        }
        if (connected) runCatching { MessageFeed.posted(this,sbn); Suggestions.alert(this,sbn.key) }
        if (!connected || sbn.packageName != getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return
        val n = sbn.notification
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val missed = n.category == Notification.CATEGORY_MISSED_CALL ||
            CallRules.missedLabel(title) || CallRules.missedLabel(text)
        val buttons = n.actions.orEmpty().mapNotNull { a ->
            val task = CallRules.button(a.title?.toString().orEmpty()) ?: return@mapNotNull null
            val intent = a.actionIntent ?: return@mapNotNull null
            task to intent
        }.toMap()
        val incoming = !missed && n.category == Notification.CATEGORY_CALL &&
            (CallTask.ANSWER in buttons || n.extras.getInt("android.callType",0) == 1)
        if (!incoming && ringingKey == sbn.key) stopRinging()
        if (!incoming && !missed) {
            seen.remove(sbn.key)
            return
        }
        if (incoming) {
            if (ringingKey != sbn.key) stopRinging()
            ringingKey = sbn.key
            controls = buttons
        }
        val name = CallRules.caller(title,text)
        val identity = name to missed
        if (seen.put(sbn.key,identity) == identity) return
        store.record(CallAlert(System.currentTimeMillis(),name,missed))
        if (incoming && store.announce) announce(sbn.key,name)
    }

    private fun announce(key: String, name: String) {
        if (getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
        speaker?.shutdown()
        speaker = TextToSpeech(this) { result ->
            android.os.Handler(mainLooper).post {
                if (result != TextToSpeech.SUCCESS || ringingKey != key || !store.announce) return@post
                val tts = speaker ?: return@post
                val tamil = store.tamil
                val language = if (tamil) "ta" else "en"
                val voice = tts.voices?.firstOrNull { it.locale.language == language && !it.isNetworkConnectionRequired } ?: return@post
                if (tts.setVoice(voice) != TextToSpeech.SUCCESS) return@post
                tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                val who = if (CallRules.phone(name) != null || name.isBlank()) "" else name
                val message = if (tamil) "உள்வரும் அழைப்பு $who" else if (who.isEmpty()) "Incoming call" else "Call from $who"
                tts.speak(message,TextToSpeech.QUEUE_FLUSH,null,"caller")
            }
        }
    }
}
