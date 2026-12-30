package com.mysuccessai.voice

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech

class Preview(val key: String, val source: String, val title: String, val body: String,
              val time: Long, val open: PendingIntent?, val reply: Notification.Action?,
              val address: String = "", val subject: String = "",val thread:String="") {
    internal var chatKey:ChatKey?=null
    val important = MessageRules.important(body)
    var reviewed = false
    var dismissed = false
    var alerted = false
    var firstSeen = time
    fun inherit(old:Preview?) {
        if (old==null || old.title!=title || old.body!=body || old.source!=source || old.subject!=subject) return
        dismissed=old.dismissed
        alerted=old.alerted
        firstSeen=old.firstSeen
    }
}

// Android dispatches notification callbacks and UI interactions on the main thread.
object MessageFeed {
    internal val away=AwayReplies()
    private val items = mutableMapOf<String, Preview>()
    private var voice: TextToSpeech? = null
    fun prefs(ctx: Context) = ctx.getSharedPreferences("messages",Context.MODE_PRIVATE)
    fun current(p: Preview) = items[p.key] === p
    fun remove(key: String) { items.remove(key) }
    fun clear() {
        away.clear()
        items.clear()
        voice?.shutdown()
        voice = null
    }
    fun rows(view: InboxView) = items.values.filter {
        when(view) {
            InboxView.IMPORTANT -> it.important
            InboxView.WHATSAPP -> it.source.startsWith("WhatsApp")
            InboxView.SMS -> it.source == "SMS"
            else -> true
        }
    }.sortedByDescending { it.time }

    fun posted(ctx: Context, sbn: StatusBarNotification) {
        val settings = prefs(ctx)
        if (!settings.getBoolean("enabled",false)) return
        val source = MessageRules.channel(sbn.packageName,Telephony.Sms.getDefaultSmsPackage(ctx)) ?: return
        val n = sbn.notification
        val previous = items.remove(sbn.key)
        if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_MISSED_CALL) return
        val extras = n.extras
        val last = (extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle)
        if (n.category != Notification.CATEGORY_MESSAGE && last == null && source != "SMS") return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = (last?.getCharSequence("text") ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isBlank() || body.isBlank() || MessageRules.sensitive(body) || MessageRules.sensitive(title)) return
        val action = n.actions.orEmpty().firstOrNull { a ->
            a.actionIntent?.creatorPackage == sbn.packageName &&
                a.remoteInputs?.any { it.allowFreeFormInput } == true &&
                (a.semanticActionCompat() || a.title?.toString()?.lowercase() in setOf("reply","பதிலளி","பதில்"))
        }
        val item = Preview(sbn.key,source,title.take(120),body.take(2000),sbn.postTime,n.contentIntent,action)
        // Never authorize by display name alone. Missing sender metadata can be our own reply.
        val conversation=extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            .takeUnless { it.isNullOrEmpty() } ?: title
        val shortcut=n.shortcutId
        val sender=last?.getCharSequence("sender") ?: if(android.os.Build.VERSION.SDK_INT>=28)
            (last?.getParcelable("sender_person") as? Person)?.name else null
        if(source.startsWith("WhatsApp") && action!=null && !shortcut.isNullOrBlank() &&
            !sender.isNullOrBlank() && conversation.length<=120 && !MessageRules.sensitive(conversation)) {
            item.chatKey=ChatKey(sbn.packageName,android.os.UserHandle.getUserHandleForUid(sbn.uid).hashCode(),shortcut,conversation)
        }
        val repeated = previous?.title == item.title && previous.body == item.body
        item.inherit(previous)
        if (repeated) item.reviewed = previous!!.reviewed
        items[item.key] = item
        if (items.size > 80) items.values.minByOrNull { it.time }?.let { remove(it.key) }
        val chat=item.chatKey
        if(chat!=null && current(item) && CallListener.connected &&
            !ctx.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            val response=away.take(chat,last?.getLong("time",0L) ?: 0L,System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime(),sender.toString())
            val rule=away.current(chat)
            if(response!=null && rule?.ai==true) {
                val timestamp=last?.getLong("time",0L) ?: 0L
                fun allowed()=away.current(chat)===rule && current(item) && CallListener.connected &&
                    settings.getBoolean("enabled",false) && System.currentTimeMillis()-timestamp in 0L..120000L &&
                    !ctx.getSystemService(KeyguardManager::class.java).isDeviceLocked
                if(!ContextReply.eligible(item.body)) return
                val now=android.os.SystemClock.elapsedRealtime()
                val context=rule.history.context(now)
                if(rule.profile.memory) rule.history.record(now,item.body)
                fun respond(lines:List<String>,retry:Boolean) {
                    OnPhone.suggest(ctx,item.body,::allowed,rule.profile,lines) { result ->
                        if(result==null || !allowed()) return@suggest
                        val finished=android.os.SystemClock.elapsedRealtime()
                        if(rule.history.repeated(finished,result)) {
                            if(retry) respond(lines+"Avoid this repeated response: $result",false)
                            return@suggest
                        }
                        val sent=send(ctx,item,"[Auto] $result")
                        if(sent && rule.profile.memory) rule.history.record(finished,result,true)
                    }
                }
                respond(context,true)
                return
            }
            if(response!=null) {
                val sent=send(ctx,item,response)
                android.widget.Toast.makeText(ctx,if(sent) "Auto-reply handed to WhatsApp" else "Auto-reply failed for this message.",android.widget.Toast.LENGTH_SHORT).show()
                if(sent) return
            }
        }
        if (!repeated && settings.getBoolean("announce",false)) announce(ctx,item)
    }

    private fun Notification.Action.semanticActionCompat() =
        android.os.Build.VERSION.SDK_INT >= 28 && semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY

    fun send(ctx: Context, p: Preview, body: String): Boolean {
        if (!current(p) || body.isBlank() || ctx.getSystemService(KeyguardManager::class.java).isDeviceLocked) return false
        val action = p.reply ?: return false
        val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: return false
        val intent = Intent()
        val result = Bundle().apply { putCharSequence(input.resultKey,body) }
        return runCatching {
            RemoteInput.addResultsToIntent(arrayOf(input),intent,result)
            action.actionIntent.send(ctx,0,intent)
            remove(p.key)
        }.isSuccess
    }

    private fun announce(ctx: Context,p: Preview) {
        if (ctx.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
        voice?.shutdown()
        voice = TextToSpeech(ctx.applicationContext) { result ->
            android.os.Handler(ctx.mainLooper).post {
                if (result != TextToSpeech.SUCCESS || !current(p) || !prefs(ctx).getBoolean("announce",false)) return@post
                val tamil = CallStore(ctx).tamil
                val t = voice ?: return@post
                val lang = if (tamil) "ta" else "en"
                val offline = t.voices?.firstOrNull { it.locale.language == lang && !it.isNetworkConnectionRequired } ?: return@post
                if (t.setVoice(offline) == TextToSpeech.SUCCESS)
                    t.speak(if (tamil) "புதிய ${p.source} செய்தி" else "New ${p.source} message",TextToSpeech.QUEUE_FLUSH,null,"new")
            }
        }
    }
}
