package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.media.*
import android.speech.*
import android.view.WindowManager
import android.widget.*

/** Separate on-device listener. Results never enter the assistant command router. */
class VoiceLab(private val host:Activity) {
    private var recognizer:SpeechRecognizer?=null
    private val timer=Handler(Looper.getMainLooper())
    @Volatile private var ticket=0
    private fun stop() {
        ticket++
        timer.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer=null
    }
    private var panel:AlertDialog?=null
    fun close() { panel?.dismiss(); stop() }
    fun open() {
        val tamil=host.getPreferences(Context.MODE_PRIVATE).getBoolean("tamil",false)
        val info=TextView(host).apply {
            setPadding(32,20,32,20)
            text="Choose a language and enter a test phrase. No commands will run. The recognizer must support offline speech. Pack downloads can use mobile data."
        }
        val langs=Spinner(host).apply {
            adapter=ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,listOf("English · India","தமிழ் · India"))
        }
        langs.setSelection(if(tamil) 1 else 0)
        val phrase=EditText(host).apply {
            isSaveEnabled=false
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText(if(tamil) "மணி என்ன" else "Open Bluetooth settings")
        }
        val check=Button(host).apply { text="Check offline support"; isAllCaps=false }
        val tune=Button(host).apply { text="Calibrate Hey Success · 5 seconds"; isAllCaps=false }
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; addView(tune); addView(langs); addView(phrase); addView(check); addView(info) }
        val d=AlertDialog.Builder(host).setTitle("Voice check").setView(ScrollView(host).apply { addView(box) })
            .setPositiveButton("Test",null).setNeutralButton("Get pack",null).setNegativeButton("Close",null).create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.setOnDismissListener { stop(); panel=null }
        panel=d
        d.show()
        tune.setOnClickListener {
            if(host.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),193)
                return@setOnClickListener
            }
            stop()
            val id=ticket
            val controls=listOf(tune,check,d.getButton(-1),d.getButton(-3))
            controls.forEach { it.isEnabled=false }
            tune.text="Stay quiet for two seconds…"
            info.text="Then say Hey Success twice at your usual distance. Only a sensitivity number is saved."
            Thread {
                val result=runCatching {
                    val format=AudioFormat.ENCODING_PCM_16BIT
                    val channel=AudioFormat.CHANNEL_IN_MONO
                    val min=AudioRecord.getMinBufferSize(16000,channel,format)
                    check(min>0)
                    val mic=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,channel,format,maxOf(32000,min*2))
                    try {
                        mic.startRecording()
                        val frame=ShortArray(1600)
                        val samples=mutableListOf<Int>()
                        repeat(50) { i ->
                            check(ticket==id)
                            if(i==20) timer.post { if(ticket==id) tune.text="Now say “Hey Success” twice" }
                            val n=mic.read(frame,0,frame.size)
                            check(n>0)
                            samples.add(VoiceTuning.rms(frame,n))
                        }
                        check(mic.routedDevice?.type==AudioDeviceInfo.TYPE_BUILTIN_MIC)
                        VoiceTuning.calibrate(samples.subList(4,20),samples.drop(20))
                    } finally { mic.release() }
                }.getOrNull()
                timer.post {
                    if(ticket==id && d.isShowing) {
                        controls.forEach { it.isEnabled=true }
                        tune.text="Calibrate again"
                        if(result==null) info.text="Use the phone microphone. Try a quieter spot and speak after the prompt."
                        else {
                            host.getPreferences(Context.MODE_PRIVATE).edit().putInt("voiceFloor",result).putInt("wakeSensitivity",3).apply()
                            info.text="Adaptive sensitivity saved. Close and start Hands-free to use it."
                        }
                    }
                }
            }.start()
        }
        fun start(pack:Boolean,inspect:Boolean=false,shortTag:Boolean=false) {
            stop()
            if (Build.VERSION.SDK_INT<31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(host)) {
                info.text="No Android on-device recognizer available."; return
            }
            if (!pack && !inspect && host.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),193)
                info.text="Grant microphone access and tap Test again."; return
            }
            val expected=phrase.text.toString().trim().take(160)
            if (!pack && !inspect && expected.isEmpty()) { info.text="Enter a phrase first."; return }
            val tag=if (langs.selectedItemPosition==0) "en-IN" else if(shortTag) "ta" else "ta-IN"
            val name=if(tag=="en-IN") "English" else "Tamil"
            val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,tag)
            runCatching {
                val r=SpeechRecognizer.createOnDeviceSpeechRecognizer(host)
                recognizer=r
                if(inspect) {
                    if(Build.VERSION.SDK_INT<33) { stop(); info.text="Tap Test to check this phone."; return }
                    info.text="Checking $name…"
                    r.checkRecognitionSupport(intent,host.mainExecutor,object:RecognitionSupportCallback {
                        override fun onSupportResult(support:RecognitionSupport) {
                            if(recognizer!==r) return
                            fun matches(tags:List<String>)=tags.any { it.equals(tag,true) || it.equals(tag.substringBefore("-"),true) }
                            info.text=when {
                                matches(support.installedOnDeviceLanguages) -> "$name pack installed. Tap Test."
                                matches(support.pendingOnDeviceLanguages) -> "$name download is pending. Check again later."
                                matches(support.supportedOnDeviceLanguages) -> "$name pack available. Tap Get pack."
                                else -> "No offline $name pack reported. Try Test or check Android speech settings."
                            }
                            stop()
                        }
                        override fun onError(error:Int) {
                            if(recognizer!==r) return
                            info.text="Provider could not check packs ($error). Tap Test."
                            stop()
                        }
                    })
                    timer.postDelayed({ stop(); info.text="No response. Try Test." },15000)
                    return
                }
                if (pack) {
                    if(Build.VERSION.SDK_INT>=34) {
                        info.text="Requesting $name pack…"
                        r.triggerModelDownload(intent,host.mainExecutor,object:ModelDownloadListener {
                            private fun done(message:String) {
                                if(recognizer!==r) return
                                info.text=message
                                stop()
                            }
                            override fun onProgress(completedPercent:Int) {
                                if(recognizer===r) info.text="$name · $completedPercent%"
                            }
                            override fun onSuccess()=done("$name ready. Tap Test.")
                            override fun onScheduled()=done("$name download scheduled. Check offline support later.")
                            override fun onError(error:Int)=done(SpeechLanguages.reason(error,name,true)+" Check Android speech settings.")
                        })
                        return
                    }
                    if (Build.VERSION.SDK_INT>=33) {
                        r.triggerModelDownload(intent)
                        info.text="Requested pack. Android controls availability. Test after installation."
                        timer.postDelayed({ stop() },5000L)
                    } else { stop(); info.text="Use Android speech settings to install packs." }
                    return
                }
                SpeechProfile.configure(intent,host.getPreferences(Context.MODE_PRIVATE),false)
                val started=SystemClock.elapsedRealtime()
                info.text="Starting…"
                r.setRecognitionListener(object:RecognitionListener {
                    override fun onReadyForSpeech(p:Bundle?) { if (r===recognizer) info.text="Listening · say the test phrase" }
                    override fun onResults(p:Bundle?) {
                        if (r!==recognizer) return
                        val options=VoiceTuning.alternatives(p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty())
                        val heard=options.firstOrNull().orEmpty()
                        info.text="Heard · "+heard+"\n"+PrivateRules.compare(expected,heard)+"\nElapsed · "+(SystemClock.elapsedRealtime()-started)+" ms including speech"+options.drop(1).joinToString("") { "\nAlso heard · $it" }
                        stop()
                    }
                    override fun onError(code:Int) {
                        if (r!==recognizer) return
                        stop()
                        if((code==12 || code==13) && tag=="ta-IN") start(false,shortTag=true)
                        else info.text=SpeechLanguages.reason(code,name,true)
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onBufferReceived(data:ByteArray?) {}
                    override fun onPartialResults(p:Bundle?) {}
                    override fun onEvent(type:Int,p:Bundle?) {}
                    override fun onEndOfSpeech() {}
                    override fun onRmsChanged(value:Float) {}
                })
                intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,5)
                SpeechProfile.configure(intent,host.getPreferences(Context.MODE_PRIVATE),false)
                r.startListening(intent)
                timer.postDelayed({ stop(); info.text="Test timed out." },25000)
            }.onFailure { stop(); info.text="Speech service unavailable." }
        }
        check.setOnClickListener { start(false,inspect=true) }
        d.getButton(-1).setOnClickListener { start(false) }
        d.getButton(-3).setOnClickListener { start(true) }
    }
}
