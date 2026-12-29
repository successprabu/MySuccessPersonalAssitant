package com.mysuccessai.voice

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.speech.*
import android.view.WindowManager
import android.widget.*

/** Separate on-device listener. Results never enter the assistant command router. */
class VoiceLab(private val host:Activity) {
    private var recognizer:SpeechRecognizer?=null
    private val timer=Handler(Looper.getMainLooper())
    private fun stop() {
        timer.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer=null
    }
    private var panel:AlertDialog?=null
    fun close() { panel?.dismiss(); stop() }
    fun open() {
        val info=TextView(host).apply {
            setPadding(32,20,32,20)
            text="Choose a language and enter a test phrase. No commands will run. The recognizer must support offline speech. Pack downloads can use mobile data."
        }
        val langs=Spinner(host).apply {
            adapter=ArrayAdapter(host,android.R.layout.simple_spinner_dropdown_item,listOf("English · India","தமிழ் · India"))
        }
        val phrase=EditText(host).apply {
            isSaveEnabled=false
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setText("Open Bluetooth settings")
        }
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; addView(langs); addView(phrase); addView(info) }
        val d=AlertDialog.Builder(host).setTitle("Offline voice check").setView(ScrollView(host).apply { addView(box) })
            .setPositiveButton("Test",null).setNeutralButton("Get pack",null).setNegativeButton("Close",null).create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.setOnDismissListener { stop(); panel=null }
        panel=d
        d.show()
        fun start(pack:Boolean) {
            stop()
            if (Build.VERSION.SDK_INT<31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(host)) {
                info.text="No Android on-device recognizer available."; return
            }
            if (!pack && host.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
                host.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),193)
                info.text="Grant microphone access and tap Test again."; return
            }
            val expected=phrase.text.toString().trim().take(160)
            if (!pack && expected.isEmpty()) { info.text="Enter a phrase first."; return }
            val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,if (langs.selectedItemPosition==0) "en-IN" else "ta-IN")
            runCatching {
                val r=SpeechRecognizer.createOnDeviceSpeechRecognizer(host)
                recognizer=r
                if (pack) {
                    if (Build.VERSION.SDK_INT>=33) {
                        r.triggerModelDownload(intent)
                        info.text="Requested pack. Android controls availability. Test after installation."
                        timer.postDelayed({ stop() },5000L)
                    } else { stop(); info.text="Use Android speech settings to install packs." }
                    return
                }
                SpeechProfile.configure(intent,host.getPreferences(Context.MODE_PRIVATE),true)
                val started=SystemClock.elapsedRealtime()
                info.text="Starting…"
                r.setRecognitionListener(object:RecognitionListener {
                    override fun onReadyForSpeech(p:Bundle?) { if (r===recognizer) info.text="Listening · say the test phrase" }
                    override fun onResults(p:Bundle?) {
                        if (r!==recognizer) return
                        val heard=p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        info.text="Heard · "+heard+"\n"+PrivateRules.compare(expected,heard)+"\nElapsed · "+(SystemClock.elapsedRealtime()-started)+" ms including speech"
                        stop()
                    }
                    override fun onError(code:Int) {
                        if (r!==recognizer) return
                        stop()
                        info.text="Recognition failed ($code). Check language packs and microphone."
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onBufferReceived(data:ByteArray?) {}
                    override fun onPartialResults(p:Bundle?) {}
                    override fun onEvent(type:Int,p:Bundle?) {}
                    override fun onEndOfSpeech() {}
                    override fun onRmsChanged(value:Float) {}
                })
                r.startListening(intent)
                timer.postDelayed({ stop(); info.text="Test timed out." },25000)
            }.onFailure { stop(); info.text="Speech service unavailable." }
        }
        d.getButton(-1).setOnClickListener { start(false) }
        d.getButton(-3).setOnClickListener { start(true) }
    }
}
