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
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; addView(langs); addView(phrase); addView(check); addView(info) }
        val d=AlertDialog.Builder(host).setTitle("Offline voice check").setView(ScrollView(host).apply { addView(box) })
            .setPositiveButton("Test",null).setNeutralButton("Get pack",null).setNegativeButton("Close",null).create()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        d.setOnDismissListener { stop(); panel=null }
        panel=d
        d.show()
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
                        val heard=p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        info.text="Heard · "+heard+"\n"+PrivateRules.compare(expected,heard)+"\nElapsed · "+(SystemClock.elapsedRealtime()-started)+" ms including speech"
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
                r.startListening(intent)
                timer.postDelayed({ stop(); info.text="Test timed out." },25000)
            }.onFailure { stop(); info.text="Speech service unavailable." }
        }
        check.setOnClickListener { start(false,inspect=true) }
        d.getButton(-1).setOnClickListener { start(false) }
        d.getButton(-3).setOnClickListener { start(true) }
    }
}
