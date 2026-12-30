package com.mysuccessai.voice

import android.Manifest.permission.*
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.*
import android.widget.*
import java.lang.ref.WeakReference

class HandsFree(private val host: MainActivity, private val button: Button,
                private val status: TextView, private val busy: () -> Boolean,
                private val speakBusy: () -> Boolean, private val canFollow: () -> Boolean,
                private val begin: () -> Unit, private val cancelSpeech: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var headset = false
    private var follow = false
    private var extended = false
    private var duration = 15
    private var profile = 0
    private var batteryGuard = true
    private var phoneLimit=8
    private var remaining = 0
    private var automatic = false
    private var waiting = false
    private var replyQueued = false
    private var stamp = 0
    private val service get() = WakeService.current
    private fun ready() = host.hasWindowFocus() && !host.isFinishing && !host.isDestroyed &&
        !host.getSystemService(KeyguardManager::class.java).isDeviceLocked &&
        host.getSystemService(PowerManager::class.java).isInteractive

    fun attach() {
        WakeService.screen = WeakReference(host)
        render()
    }
    fun detach() {
        if (WakeService.screen.get() === host) WakeService.screen.clear()
        reset()
    }
    fun render() {
        button.text = service?.let { "Stop  •  ${it.timeLabel}\n${it.state}" } ?: "Hands-free  •  Hey Success"
    }
    fun options() {
        if (service!=null) { stop(); return }
        if (busy()) return
        val box = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20*resources.displayMetrics.density).toInt()
            setPadding(pad,0,pad,pad)
        }
        val times = Spinner(host).apply {
            adapter = ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,
                listOf("15 minutes","30 minutes","1 hour","Until stopped · more battery use"))
        }
        val sensitivity = Spinner(host).apply {
            adapter = ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,
                listOf("Balanced • standard mic","Sensitive • quiet voice","Lower sensitivity • noisy room"))
        }
        sensitivity.setSelection(host.getPreferences(Activity.MODE_PRIVATE)
            .getInt("wakeSensitivity",0).coerceIn(0,2))
        val greeting=CheckBox(host).apply {
            text="Answer Hey Success aloud before listening"
            isChecked=host.getPreferences(Activity.MODE_PRIVATE).getBoolean("wakeGreeting",true)
        }
        val guard = CheckBox(host).apply { text = "Stop at 15% battery unless charging"; isChecked = true }
        val bt = CheckBox(host).apply { text = "Prefer a Bluetooth headset" }
        val chat = CheckBox(host).apply { text = "Phone and AI • listen for up to 3 follow-ups" }
        val continuous=CheckBox(host).apply {
            isChecked=host.getPreferences(Activity.MODE_PRIVATE).getBoolean("extendedPhone",false)
            text="Phone conversation • up to 8 follow-ups (16 with extended turns in Privacy). For 15 seconds after commands, navigation and media shortcuts also work without Hey Success. Nearby speech can trigger actions."
        }
        box.addView(TextView(host).apply {
            text = "The microphone stays on during this session. Wake detection runs locally. Say “Hey Success” and wait for Listening before speaking. Android speech recognition may use the network. In AI modes, speech after a wake or follow-up goes to the selected model. Nearby voices can trigger commands, including enabled direct calls.\n\nWith Voice navigation enabled and the screen unlocked, try “Hey Success open assistant”, “Hey Success close app” or “Hey Success go back”. Screen controls in selected apps can respond to nearby speech. Say “Hey Success scroll down” or “Hey Success control” and wait for the beep.\n\nWith the screen off or another app open, use one phrase: “Hey Success battery level”, “Hey Success what time is it”, or “Hey Success stop listening”.\n\nUse Stop in the notification to end early. Continuous use consumes battery."
        })
        box.addView(times)
        box.addView(sensitivity)
        box.addView(greeting)
        box.addView(guard)
        box.addView(bt)
        box.addView(continuous)
        box.addView(chat)
        AlertDialog.Builder(host).setTitle("Hands-free session")
            .setView(ScrollView(host).apply { addView(box) })
            .setNegativeButton("Cancel",null).setPositiveButton("Start") { _,_ ->
                duration = listOf(15,30,60,0)[times.selectedItemPosition]
                profile = sensitivity.selectedItemPosition
                batteryGuard = guard.isChecked
                headset = bt.isChecked
                extended = continuous.isChecked
                host.getPreferences(Activity.MODE_PRIVATE).edit().putBoolean("extendedPhone",extended).putInt("wakeSensitivity",profile).putBoolean("wakeGreeting",greeting.isChecked).apply()
                follow = chat.isChecked
                val permissions = mutableListOf(RECORD_AUDIO)
                if (Build.VERSION.SDK_INT>=33) permissions.add(POST_NOTIFICATIONS)
                if (Build.VERSION.SDK_INT>=31 && headset) permissions.add(BLUETOOTH_CONNECT)
                val missing = permissions.filter { host.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) start() else host.requestPermissions(missing.toTypedArray(),81)
            }.show()
    }
    fun start() {
        if (host.checkSelfPermission(RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED ||
            !host.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
            status.text = "Allow microphone and notifications to start hands-free."
            return
        }
        if (Build.VERSION.SDK_INT>=31 && host.checkSelfPermission(BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)
            headset=false
        status.text = "Starting offline listener…"
        runCatching {
            host.startForegroundService(Intent(host,WakeService::class.java).putExtra("minutes",duration)
                .putExtra("guard",batteryGuard).putExtra("profile",profile)
                .putExtra("extended",extended).putExtra("headset",headset).putExtra("follow",follow))
        }.onFailure { status.text = "Start hands-free while the app is visible." }
    }
    fun stop() {
        host.stopService(Intent(host,WakeService::class.java))
        stopped(null)
    }
    fun stopped(reason: String?) {
        val cancel = automatic
        reset()
        if (cancel) cancelSpeech()
        status.text = reason ?: "Hands-free off"
        render()
    }
    fun reset() {
        stamp++
        handler.removeCallbacksAndMessages(null)
        automatic=false
        waiting=false
        remaining=0
        replyQueued=false
        service?.resumeWake()
    }
    private var retried=false
    fun retryOnce() {
        val s=service ?: return
        if (!automatic || retried || !ready()) return
        retried=true
        val turn=++stamp
        status.text="Couldn’t hear clearly • Retrying once…"
        fun retry(checks:Int) {
            if (stamp!=turn || service!==s) return
            if (!ready() || busy() || checks==0) { reset(); return }
            if (speakBusy()) handler.postDelayed({ retry(checks-1) },200) else startCommand()
        }
        handler.postDelayed({ retry(30) },650)
    }
    fun wake(): Boolean {
        val s = service ?: return false
        if (!ready() || busy() || speakBusy() || waiting) return false
        phoneLimit=if (host.getPreferences(Activity.MODE_PRIVATE).getBoolean("longTurns",false)) 16 else 8
        remaining = if (s.extended && host.phoneReady()) phoneLimit else if (s.followUps) 3 else 0
        retried=false
        automatic = true
        startCommand()
        return true
    }
    fun signalReady() {
        if (!automatic || !ready()) return
        val audio=host.getSystemService(AudioManager::class.java)
        if (audio.ringerMode!=AudioManager.RINGER_MODE_NORMAL ||
            host.getSystemService(NotificationManager::class.java).currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL) return
        runCatching {
            val tone=android.media.ToneGenerator(AudioManager.STREAM_MUSIC,25)
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP,90)
            host.window.decorView.postDelayed({ tone.release() },300)
        }
    }
    fun manual() {
        reset()
        startCommand()
    }
    private fun startCommand() {
        val s = service
        if (s==null) { if (!automatic) begin(); return }
        val turn = ++stamp
        waiting=true
        replyQueued=false
        s.pauseForCommand {
            handler.postDelayed({
                if (turn==stamp && service===s) {
                    waiting=false
                    if (ready()) begin() else reset()
                }
            },160)
        }
    }
    fun intercept(text: String,allowWake:Boolean): Boolean {
        val s=service ?: return false
        if(allowWake && ready() && WakeRules.greeting(text)) {
            stamp++
            handler.removeCallbacksAndMessages(null)
            waiting=false
            replyQueued=false
            s.wakeAgain()
            return true
        }
        if (WakeRules.stop(text)) { stop(); return true }
        if (WakeRules.end(text)) { service?.endShortcuts(); reset(); status.text = "Waiting for Hey Success"; return true }
        return false
    }
    fun extraTurn() = automatic && service?.extended==true && remaining<phoneLimit
    fun commandHeard() {
        if (automatic && service?.extended==true && host.phoneReady()) {
            replyQueued=true
            service?.extendShortcuts()
        }
    }
    fun spokenReply() {
        if (automatic) replyQueued=true
    }
    fun finished() {
        val s = service ?: return
        val turn = ++stamp
        val until = SystemClock.elapsedRealtime()+135000
        fun check() {
            if (stamp!=turn || service!==s) return
            if (!ready() || SystemClock.elapsedRealtime()>until) { reset(); return }
            if (busy() || speakBusy()) { handler.postDelayed({ check() },400); return }
            val extended=s.extended && host.phoneReady()
            if (automatic && replyQueued && WakeRules.canContinue(remaining,ready(),s.followUps || extended,canFollow() || extended)) {
                remaining--
                retried=false
                startCommand()
            } else reset()
        }
        handler.postDelayed({ check() },850)
    }
}
