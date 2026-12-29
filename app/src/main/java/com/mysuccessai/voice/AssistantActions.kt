package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.WindowManager

class AssistantActions(private val host: Activity, private val messages: Messages,
                       private val speech: () -> TextToSpeech?, private val speak: () -> Boolean,
                       private val show: (String) -> Unit) {
    private var generation = 0
    private var last: java.lang.ref.WeakReference<Preview>? = null
    private fun unlocked() = !host.getSystemService(KeyguardManager::class.java).isDeviceLocked
    fun cancel() {
        generation++
        speech()?.setOnUtteranceProgressListener(null)
    }
    fun clear() { cancel(); last = null }
    private fun launch(intent: Intent?) = intent != null && runCatching { host.startActivity(intent) }.isSuccess
    private fun openPackage(pkg: String) = launch(host.packageManager.getLaunchIntentForPackage(pkg))
    private fun whatsapp() {
        if (!openPackage("com.whatsapp") && !openPackage("com.whatsapp.w4b")) show("WhatsApp unavailable.")
    }
    private fun open(name: String) {
        if (name == "whatsapp") return whatsapp()
        val pm = host.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(launcher,0).filter {
            it.loadLabel(pm).toString().trim().replace(" ","").equals(name.replace(" ",""),true)
        }.map { it.activityInfo.packageName }.distinct()
        when(matches.size) {
            0 -> show("No app found. Say the name shown on your home screen.")
            1 -> if (!openPackage(matches.first())) show("Could not open that app.")
            else -> AlertDialog.Builder(host).setTitle("Choose an app").setItems(matches.toTypedArray()) { _,i ->
                if (unlocked()) openPackage(matches[i])
            }.show()
        }
    }
    private fun youtube(video: Request.Video) {
        val pkg = "com.google.android.youtube"
        if (video.play && launch(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage(pkg).putExtra(SearchManager.QUERY,video.query)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS,""))) return
        val uri = Uri.parse("https://www.youtube.com/results").buildUpon()
            .appendQueryParameter("search_query",video.query).build()
        if (!launch(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) && !launch(Intent(Intent.ACTION_VIEW,uri)))
            show("YouTube and browser unavailable.")
    }
    private fun share(body: String, sms: Boolean, item: Preview? = null) {
        val target = if (sms) "SMS" else "WhatsApp"
        val dialog = AlertDialog.Builder(host).setTitle("Draft message in $target?")
            .setMessage(body).setNegativeButton("Cancel",null)
            .setPositiveButton("Choose recipient") { _,_ ->
                if (!unlocked() || (item != null && !MessageFeed.current(item))) return@setPositiveButton show("Preview expired.")
                val ok = if (sms) launch(Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:")).putExtra("sms_body",body))
                    else listOf("com.whatsapp","com.whatsapp.w4b").any {
                        launch(Intent(Intent.ACTION_SEND).setPackage(it).setType("text/plain").putExtra(Intent.EXTRA_TEXT,body))
                    }
                if (!ok) show("$target unavailable.")
            }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }
    fun run(cmd: Request) {
        if (!unlocked()) return
        cancel()
        when(cmd) {
            is Request.Compose -> share(cmd.text,cmd.sms)
            is Request.Video -> youtube(cmd)
            is Request.Launch -> open(cmd.name)
            Request.Home -> if (!launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))) show("Home unavailable.")
            else -> {
                if (!MessageFeed.prefs(host).getBoolean("enabled",false) || !CallListener.connected)
                    return messages.show(InboxView.ALL)
                val view = when(cmd) {
                    is Request.Inbox -> cmd.view
                    is Request.Reply -> cmd.view
                    else -> InboxView.ALL
                }
                val rows = MessageFeed.rows(view)
                if (cmd is Request.Inbox) {
                    val batch = if (cmd.latest) rows.take(1) else rows.filterNot { it.reviewed }.take(5)
                    if (batch.isEmpty()) return show("No matching new previews. Try a fresh WhatsApp or SMS notification.")
                    return read(batch,cmd)
                }
                val item = if (cmd is Request.Reply && cmd.view != InboxView.ALL) rows.firstOrNull()
                    else if (last != null) last?.get() else rows.firstOrNull()
                if (item == null || !MessageFeed.current(item)) return show("Read a current message first.")
                if (cmd is Request.Reply) messages.compose(item,initial=cmd.text)
                if (cmd is Request.Forward) share(item.body,cmd.sms,item)
            }
        }
    }

    private fun read(batch: List<Preview>, cmd: Request.Inbox) {
        last = java.lang.ref.WeakReference(batch.first())
        val text = batch.joinToString("\n\n") { it.title + ". " + it.body.take(550) +
            if (it.body.length>550) "… Open conversation for the rest." else "" }
        show(text)
        if (!speak()) return
        val engine = speech() ?: return
        val lang = if (text.any { it in '\u0B80'..'\u0BFF' }) "ta" else "en"
        val voice = engine.voices?.firstOrNull { it.locale.language == lang && !it.isNetworkConnectionRequired }
        if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS)
            return show("Install an offline $lang voice to hear messages.\n\n$text")
        val turn = generation
        val id = "inbox-$turn"
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(key: String?) {}
            override fun onError(key: String?) {}
            override fun onDone(key: String?) {
                if (key != id) return
                host.runOnUiThread {
                    if (generation != turn) return@runOnUiThread
                    engine.setOnUtteranceProgressListener(null)
                    if (!unlocked() || !host.hasWindowFocus()) return@runOnUiThread
                    batch.filter(MessageFeed::current).forEach { it.reviewed = true }
                    if (cmd.open && cmd.view == InboxView.WHATSAPP) whatsapp()
                    else if (cmd.open && cmd.view == InboxView.SMS)
                        launch(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN,Intent.CATEGORY_APP_MESSAGING))
                }
            }
        })
        if (engine.speak(text,TextToSpeech.QUEUE_FLUSH,null,id) != TextToSpeech.SUCCESS)
            show("Could not start speech.\n\n$text")
    }
}
