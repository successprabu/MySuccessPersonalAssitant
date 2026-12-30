package com.mysuccessai.voice

import android.app.*
import android.content.Intent
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.lang.ref.WeakReference
import java.util.zip.ZipInputStream

class WakeService : Service() {
    companion object {
        const val CHANNEL = "hands_free_8"
        private const val CANCEL_FLOW="com.mysuccessai.voice.CANCEL_FLOW"
        const val STOP = "com.mysuccessai.voice.STOP_WAKE"
        var current: WakeService? = null
            private set
        var screen = WeakReference<MainActivity>(null)
        private const val ID = 810
        private val extractionLock = Any()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private var lock: PowerManager.WakeLock? = null
    private var speaker: TextToSpeech? = null
    private var voiceReady = false
    private var replyId=0L
    private var spokenId:String?=null
    private var wakeTicket=0L
    private var greetingId:String?=null
    private var greet=true
    private fun replyFinished(id:String?) {
        handler.post {
            if(!running || id==null || spokenId!=id) return@post
            if(greetingId==id) {
                greetingId=null
                spokenId=null
                awaitCommand(wakeTicket)
            } else resumeWake(300)
        }
    }
    private var headset = false
    private var routeRequested = false
    private var endAt = 0L
    private var minutes = 15
    private var profile = 0
    private var batteryGuard = true
    private val pauseLock = Object()
    val timeLabel get() = if(minutes==0) "Until stopped" else "${SessionPolicy.remaining(endAt,SystemClock.elapsedRealtime())} min left"
    private fun lowPower(): Boolean {
        if (!batteryGuard) return false
        val battery = getSystemService(BatteryManager::class.java)
        return SessionPolicy.lowBattery(battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),battery.isCharging)
    }
    private val monitor = object : Runnable {
        override fun run() {
            if (!running) return
            if (lowPower()) { fail("Hands-free off • Battery at 15% or below"); return }
            screen.get()?.wakeStatus()
            if (notices.areNotificationsEnabled()) notices.notify(ID,notification())
            else { fail("Hands-free off • Notifications disabled"); return }
            handler.postDelayed(this,60000)
        }
    }
    private fun inCall(): Boolean {
        val mode = audio.mode
        return mode==AudioManager.MODE_IN_CALL || mode==AudioManager.MODE_IN_COMMUNICATION
    }
    private fun waitForResume() {
        synchronized(pauseLock) {
            while (running) {
                val now = SystemClock.elapsedRealtime()
                val waitMs = minOf(endAt-now,if (held) Long.MAX_VALUE else resumeAt-now)
                if (waitMs <= 0) return
                pauseLock.wait(waitMs)
            }
        }
    }
    var extended=false
        private set
    @Volatile private var shortUntil=0L
    fun extendShortcuts() {
        if (extended && unlocked()) shortUntil=SystemClock.elapsedRealtime()+15000
    }
    fun endShortcuts() { shortUntil=0L }
    private fun shortcuts():Boolean {
        if (!extended || SystemClock.elapsedRealtime()>=shortUntil) return false
        if (!unlocked()) { endShortcuts(); return false }
        return true
    }
    var followUps = false
        private set
    var state = "Loading offline model…"
        private set
    @Volatile private var running = false
    @Volatile private var held = false
    @Volatile private var recording = false
    @Volatile private var resumeAt = 0L
    private var failure: String? = null

    override fun onBind(intent: Intent?) = null

    private fun notification(): Notification {
        val open = Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val stop = Intent(this,WakeService::class.java).setAction(STOP)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.mic)
            .setContentTitle("MySuccess PA • Hands-free")
            .setContentText(Workflows.progress() ?: state).setSubText(timeLabel).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this,ID,open,PendingIntent.FLAG_IMMUTABLE))
            .apply {
                if (Workflows.progress()!=null) addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"Cancel steps",
                    PendingIntent.getService(this@WakeService,ID+1,Intent(this@WakeService,WakeService::class.java).setAction(CANCEL_FLOW),PendingIntent.FLAG_IMMUTABLE)).build())
            }
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"Stop",
                PendingIntent.getService(this,ID,stop,PendingIntent.FLAG_IMMUTABLE)).build())
            .build()
    }

    fun flowChanged() {
        if(running) runCatching { notices.notify(ID,notification()) }
    }
    private fun update(message: String) {
        if (!running || state == message) return
        state = message
        notices.notify(ID,notification())
        screen.get()?.wakeStatus()
    }

    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action==CANCEL_FLOW) {
            Workflows.cancelScreen()
            if(!running) stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null || intent.action == STOP) {
            Workflows.cancelScreen()
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        minutes = WakeRules.minutes(intent.getIntExtra("minutes",15))
        greet=getSharedPreferences("MainActivity",MODE_PRIVATE).getBoolean("wakeGreeting",true)
        profile = intent.getIntExtra("profile",0)
        batteryGuard = intent.getBooleanExtra("guard",true)
        headset = intent.getBooleanExtra("headset",false)
        extended=intent.getBooleanExtra("extended",false)
        followUps = intent.getBooleanExtra("follow",false)
        notices.createNotificationChannel(NotificationChannel(CHANNEL,"Hands-free microphone",NotificationManager.IMPORTANCE_LOW))
        try {
            val duration = minutes * 60000L
            endAt = if(minutes==0) Long.MAX_VALUE else SystemClock.elapsedRealtime()+duration
            startForeground(ID,notification())
            if (lowPower()) { fail("Hands-free needs more than 15% battery or a charger."); return START_NOT_STICKY }
            if (!notices.areNotificationsEnabled() || notices.getNotificationChannel(CHANNEL).importance == 0) {
                fail("Enable hands-free notifications to show the Stop control.")
                return START_NOT_STICKY
            }
            current = this
            running = true
            screen.get()?.wakeStatus()
            handler.postDelayed(monitor,60000)
            lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MySuccessPA:voice").apply { if(minutes==0) acquire() else acquire(duration) }
            if(minutes!=0) handler.postDelayed({ stopSelf() },duration)
            speaker = TextToSpeech(this) { result ->
                handler.post {
                    val t = speaker ?: return@post
                    t.setOnUtteranceProgressListener(object:android.speech.tts.UtteranceProgressListener() {
                        override fun onStart(id:String?) {}
                        override fun onDone(id:String?)=replyFinished(id)
                        override fun onError(id:String?)=replyFinished(id)
                        override fun onStop(id:String?,interrupted:Boolean)=replyFinished(id)
                    })
                    val offline = t.voices?.firstOrNull { it.locale.language=="en" && !it.isNetworkConnectionRequired }
                    voiceReady = result == TextToSpeech.SUCCESS && offline!=null && t.setVoice(offline)==TextToSpeech.SUCCESS
                }
            }
            if (headset) runCatching { route() }
            Thread({ listenLoop() },"PA-offline-wake").start()
        } catch (_: Exception) { fail("Could not start hands-free. Check microphone and headset permissions.") }
        return START_NOT_STICKY
    }

    private fun route() {
        if (Build.VERSION.SDK_INT >= 31) {
            val device = audio.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (device != null) routeRequested = audio.setCommunicationDevice(device)
        } else if (audio.isBluetoothScoAvailableOffCall) {
            audio.startBluetoothSco()
            routeRequested = true
        }
    }

    private fun modelPath(): String = synchronized(extractionLock) {
        val folder = File(noBackupFilesDir,"vosk-model-small-en-us-0.15")
        if (!File(folder,"ready").isFile) {
            folder.deleteRecursively()
            folder.mkdirs()
            ZipInputStream(assets.open("wake.zip").buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val target = File(folder,entry.name.removePrefix(folder.name+"/"))
                    require(target.canonicalPath.startsWith(folder.canonicalPath+"/"))
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { zip.copyTo(it) }
                }
            }
            check(File(folder,"am/final.mdl").isFile)
            File(folder,"ready").createNewFile()
        }
        folder.absolutePath
    }

    private fun listenLoop() {
        try {
            Model(modelPath()).use { model ->
                Recognizer(model,16000f,if (extended) WakeRules.conversationGrammar else WakeRules.GRAMMAR).use { recognizer ->
                    recognizer.setWords(true)
                    while (running && SystemClock.elapsedRealtime() < endAt) {
                        if (held || SystemClock.elapsedRealtime() < resumeAt) { waitForResume(); continue }
                        if (inCall()) {
                            handler.post { update("Paused for call") }
                            Thread.sleep(1200)
                            continue
                        }
                        recording = true
                        val result = try {
                            if (held || !running) null else capture(recognizer)
                        } finally { recording = false }
                        if (result!=null && running && !held) {
                            held = true
                            handler.post { if (running) dispatch(result) }
                        }
                    }
                }
            }
            handler.post { if (running) stopSelf() }
        } catch (_: LinkageError) {
            handler.post { if (running) fail("Offline model unavailable on this device.") }
        } catch (_: Exception) {
            handler.post { if (running) fail("Listener stopped. Check free storage, audio access and active calls.") }
        }
    }

    private fun capture(recognizer: Recognizer): WakeAction? {
        recognizer.reset()
        // Give the offline decoder a noise baseline before very short commands.
        recognizer.acceptWaveForm(ShortArray(4800),4800)
        val minimum = AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        check(minimum>0)
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,
            AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum*2,32000))
        try {
            if (headset) audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
                it.type==AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type==AudioDeviceInfo.TYPE_BLE_HEADSET
            }?.let { runCatching { mic.setPreferredDevice(it) } }
            mic.startRecording()
            check(mic.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            val tuned=getSharedPreferences("MainActivity",0).getInt("voiceFloor",75)
            var gate = SilenceGate(profile,tuned)
            val polls = AudioPoll()
            val frame = ShortArray(1600)
            var lastRoute = -1
            var result: WakeAction? = null
            while (running && !held && result==null && SystemClock.elapsedRealtime()<endAt) {
                val n = mic.read(frame,0,frame.size)
                check(n>0)
                val now = SystemClock.elapsedRealtime()
                val type = if (polls.route(now)) mic.routedDevice?.type ?: 0 else lastRoute
                if (lastRoute!=type) {
                    if(lastRoute!=-1) recognizer.reset()
                    gate=SilenceGate(profile,if(type==AudioDeviceInfo.TYPE_BUILTIN_MIC) tuned else 75)
                    lastRoute = type
                    val label = when(type) {
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth mic"
                        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone mic"
                        else -> "System mic"
                    }
                    handler.post {
                        if (!held) {
                            update(if (shortcuts()) "Quick controls • $label" else "Say Hey Success • $label")
                            if (shortcuts()) handler.postDelayed({
                                if (!held && !shortcuts()) update("Say Hey Success • $label")
                            },(shortUntil-SystemClock.elapsedRealtime()).coerceAtLeast(0)+50)
                        }
                    }
                }
                if (polls.mode(now) && inCall()) break
                gate.feed(frame,n) { samples,count ->
                    if (result==null && recognizer.acceptWaveForm(samples,count))
                        result = WakeRules.detect(recognizer.result,shortcuts())
                }
            }
            return result
        } finally {
            runCatching { mic.stop() }
            mic.release()
        }
    }

    // Yield the microphone before Android's speech service takes over.
    fun pauseForCommand(ready: () -> Unit) {
        wakeTicket++
        greetingId=null
        held = true
        if(spokenId!=null) {
            spokenId=null
            speaker?.stop()
        }
        update("Listening for a command")
        val deadline = SystemClock.elapsedRealtime()+2500
        fun checkReleased() {
            if (!running || !held) return
            if (recording && SystemClock.elapsedRealtime() >= deadline) {
                fail("Microphone busy. Close other audio apps and try again.")
                return
            }
            if (recording) handler.postDelayed({ checkReleased() },60)
            else ready()
        }
        checkReleased()
    }
    fun resumeWake(delay: Long = 450) {
        if (drafting || !running) return
        wakeTicket++
        if(greetingId!=null) speaker?.stop()
        greetingId=null
        spokenId=null
        resumeAt = SystemClock.elapsedRealtime()+delay
        held = false
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }
    fun wakeAgain() {
        if(!running || !unlocked() || inCall()) { resumeWake(); return }
        held=true
        openAndListen()
    }

    private fun openAndListen() {
        if(inCall()) { resumeWake(); return }
        if(!unlocked()) { say("Unlock and tap the My Success notification."); return }
        val ticket=++wakeTicket
        update("Hey Success heard")
        val maySound=audio.ringerMode==AudioManager.RINGER_MODE_NORMAL &&
            notices.currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL
        val t=speaker
        if(greet && maySound && t!=null) {
            val id="wake-${++replyId}"
            val accepted=runCatching {
                val tamil=CallStore(this).tamil
                val voices=t.voices.orEmpty().filter { !it.isNetworkConnectionRequired }
                val selected=voices.firstOrNull { tamil && it.locale.language=="ta" }
                    ?: voices.firstOrNull { it.locale.language=="en" } ?: return@runCatching false
                if(t.setVoice(selected)!=TextToSpeech.SUCCESS) return@runCatching false
                val words=if(selected.locale.language=="ta") "சொல்லுங்கள்" else "Yes, I'm here."
                spokenId=id
                greetingId=id
                t.speak(words,TextToSpeech.QUEUE_FLUSH,null,id)==TextToSpeech.SUCCESS
            }.getOrDefault(false)
            if(accepted) {
                handler.postDelayed({
                    if(running && ticket==wakeTicket && greetingId==id) {
                        t.stop()
                        replyFinished(id)
                    }
                },3500)
                return
            }
            greetingId=null
            spokenId=null
        }
        if(greet && maySound) runCatching {
            val tone=ToneGenerator(AudioManager.STREAM_MUSIC,40)
            tone.startTone(ToneGenerator.TONE_PROP_ACK,120)
            Handler(mainLooper).postDelayed({ tone.release() },350)
        }
        awaitCommand(ticket)
    }

    private fun awaitCommand(ticket:Long) {
        if(!running || !held || ticket!=wakeTicket) return
        if(!unlocked() || inCall()) { resumeWake(); return }
        val opening=screen.get()==null && VoiceNavigation.active?.navigate(false)==true
        fun awaitFocus(attempt:Int) {
            if(!running || !held || ticket!=wakeTicket) return
            if(!unlocked() || inCall()) { resumeWake(); return }
            if(screen.get()?.wakeCommand()==true) return
            if(screen.get()==null && ((attempt==0 && !opening) || attempt==12))
                update("Tap to speak · enable Voice navigation for hands-free")
            if(attempt>=30) {
                if(screen.get()==null) say("Tap the My Success notification.")
                else { update("Finish the current action and try again"); resumeWake() }
            } else handler.postDelayed({ awaitFocus(attempt+1) },200)
        }
        awaitFocus(0)
    }

    private var drafting=false
    fun prepareDraft(pkg:String,name:String):Boolean {
        val service=ScreenControl.active ?: return false
        if(!running || drafting || !unlocked() || inCall() || !ScreenControl.permits(this,pkg)) return false
        drafting=true
        fun finish(message:String) {
            if(!drafting) return
            drafting=false
            localControl.cancel()
            if(running && unlocked()) android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_LONG).show()
            resumeWake()
        }
        val fallback="No draft inserted. Check the chat and use the keyboard microphone."
        val deadline=SystemClock.elapsedRealtime()+8500
        fun waitForChat() {
            if(!drafting || !running) return
            if(!unlocked() || inCall() || ScreenControl.active!==service || SystemClock.elapsedRealtime()>deadline)
                return finish(fallback)
            val target=service.target()
            if(target==null || target.pkg!=pkg || !service.draft(target,name)) {
                handler.postDelayed({ waitForChat() },250)
                return
            }
            update("Preparing WhatsApp dictation")
            val started=runCatching {
                localControl.recognize(true,{
                    if(!unlocked() || inCall() || !service.draft(target,name)) finish(fallback)
                    else {
                        update("Listening for a WhatsApp draft")
                        android.widget.Toast.makeText(this,"Speak your message now",android.widget.Toast.LENGTH_SHORT).show()
                        if(audio.ringerMode==AudioManager.RINGER_MODE_NORMAL &&
                            notices.currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL)
                            runCatching {
                                val tone=ToneGenerator(AudioManager.STREAM_MUSIC,45)
                                tone.startTone(ToneGenerator.TONE_PROP_BEEP,100)
                                Handler(mainLooper).postDelayed({ tone.release() },350)
                            }
                    }
                }) { words ->
                    val text=ChatRules.draft(words)
                    if(text==null) finish("Dictation cancelled or no words heard.")
                    else if(drafting && running && unlocked() && !inCall() && ScreenControl.active===service &&
                        service.draft(target,name,text)) {
                        val kept="Not sent. Check your draft in WhatsApp."
                        val prompt="Review draft. Say Send message to send, or Cancel to keep it."
                        update(prompt)
                        handler.postDelayed({
                            if(drafting && running && unlocked() && !inCall() && ScreenControl.active===service &&
                                service.target()==target) {
                                val listening=localControl.recognize(true,{
                                    android.widget.Toast.makeText(this,prompt,android.widget.Toast.LENGTH_LONG).show()
                                }) { answer ->
                                    if(ChatRules.confirmSend(answer) && drafting && running && unlocked() && !inCall() &&
                                        ScreenControl.active===service && service.draft(target,name,text,send=true))
                                        finish("Send requested in WhatsApp.")
                                    else finish(kept)
                                }
                                if(!listening) finish(kept)
                            } else finish(kept)
                        },650)
                    }
                    else finish(fallback)
                }
            }.getOrDefault(false)
            if(!started) finish(fallback)
        }
        pauseForCommand { handler.postDelayed({ waitForChat() },550) }
        return true
    }

    private val localControl=LocalControl(this)
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isDeviceLocked &&
        getSystemService(PowerManager::class.java).isInteractive

    private fun control(act: DeviceAction?) {
        if (!unlocked() || inCall()) { resumeWake(); return }
        val service=ScreenControl.active
        val target=service?.target()
        if (service==null || target==null) { say("Select this app in Screen controls first."); return }
        fun perform(command:DeviceAction?) {
            if (!running || !held || !unlocked() || inCall()) { resumeWake(); return }
            val ok=command!=null && service.target()==target && when(command.op) {
                Op.BACK,Op.HOME,Op.RECENTS -> VoiceNavigation.active?.global(command.op)==true
                else -> service.perform(target,command)
            }
            if (ok) resumeWake(750) else say("No matching control. Try again.")
        }
        if (act!=null) { perform(act); return }
        update("Waiting for on-device speech")
        handler.postDelayed({
            if (!running || !held || !unlocked()) { resumeWake(); return@postDelayed }
            if (!localControl.listen({
                update("Listening for a screen command")
                if (audio.ringerMode==AudioManager.RINGER_MODE_NORMAL &&
                    notices.currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL)
                    runCatching { ToneGenerator(AudioManager.STREAM_MUSIC,35).also { tone ->
                    tone.startTone(ToneGenerator.TONE_PROP_BEEP,100)
                    Handler(mainLooper).postDelayed({ tone.release() },300)
                } }
            },::perform)) say("Install on-device recognition or use a direct shortcut.")
        },250)
    }
    private fun dispatch(action: WakeAction) {
        if (Workflows.progress()!=null) {
            Workflows.cancelScreen()
            if (action!=WakeAction.STOP) { say("Workflow stopped"); return }
        }
        if (action !in setOf(WakeAction.STOP,WakeAction.WAKE,WakeAction.OPEN)) extendShortcuts()
        when(action) {
            WakeAction.BACK,WakeAction.RECENTS,WakeAction.PAUSE,WakeAction.PLAY,WakeAction.NEXT,WakeAction.PREVIOUS -> {
                val op=Op.valueOf(action.name)
                if (!unlocked() || inCall()) { resumeWake(); return }
                val ok=if (op==Op.BACK || op==Op.RECENTS) VoiceNavigation.active?.global(op)==true else DeviceControls.media(this,op)
                if (ok) resumeWake(900) else say("Control unavailable")
            }
            WakeAction.LABELS -> {
                if (!unlocked() || inCall()) { resumeWake(); return }
                val labels=ScreenControl.active?.available().orEmpty()
                say(if (labels.isEmpty()) "No unique supported buttons available." else "Available buttons. "+labels.joinToString(", "))
            }
            WakeAction.CANCEL -> { endShortcuts(); resumeWake() }
            WakeAction.CONTROL -> control(null)
            WakeAction.UP -> control(DeviceAction(Op.UP))
            WakeAction.DOWN -> control(DeviceAction(Op.DOWN))
            WakeAction.SEARCH -> control(DeviceAction(Op.TAP,"search"))
            WakeAction.OPEN -> openAndListen()
            WakeAction.HOME -> {
                if (VoiceNavigation.active?.navigate(true) == true) resumeWake(900)
                else say("Unlock and tap the My Success notification.")
            }
            WakeAction.STOP -> { stopSelf(); return }
            WakeAction.WAKE -> openAndListen()
            WakeAction.BATTERY -> {
                val level = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                say("Battery $level percent")
            }
            WakeAction.TIME -> say(java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT,java.util.Locale.ENGLISH).format(java.util.Date()))
        }
    }
    private fun say(message: String) {
        update(message)
        if(voiceReady && speaker?.voice?.locale?.language!="en") {
            speaker?.voices?.firstOrNull { it.locale.language=="en" && !it.isNetworkConnectionRequired }?.let { speaker?.setVoice(it) }
        }
        if (voiceReady && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            notices.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            val id="safe-${++replyId}"
            spokenId=id
            if(speaker?.speak(message,TextToSpeech.QUEUE_FLUSH,null,id)==TextToSpeech.SUCCESS) {
                // Some TTS providers never report completion. Do not block the mic indefinitely.
                handler.postDelayed({
                    if(running && spokenId==id) {
                        spokenId=null
                        speaker?.stop()
                        resumeWake(300)
                    }
                },15000)
                return
            }
        }
        resumeWake(250)
    }
    private fun fail(message: String) { failure=message; stopSelf() }

    override fun onDestroy() {
        drafting=false
        running = false
        Workflows.cancelScreen()
        localControl.cancel()
        synchronized(pauseLock) { pauseLock.notifyAll() }
        handler.removeCallbacksAndMessages(null)
        if (current === this) current=null
        speaker?.shutdown()
        speaker=null
        runCatching { lock?.let { if (it.isHeld) it.release() } }
        if (routeRequested) runCatching {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else audio.stopBluetoothSco()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        screen.get()?.wakeStopped(failure)
        super.onDestroy()
    }
}
