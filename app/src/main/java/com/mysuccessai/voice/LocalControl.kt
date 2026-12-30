package com.mysuccessai.voice

import android.content.Intent
import android.os.*
import android.speech.*

class LocalControl(private val owner:WakeService) {
    private var engine:SpeechRecognizer?=null
    private val handler=Handler(Looper.getMainLooper())
    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        val old=engine
        engine=null
        old?.destroy()
    }
    fun listen(ready:()->Unit, complete:(DeviceAction?)->Unit)=recognize(false,ready) { words ->
        complete(words?.let(DeviceRules::screen))
    }
    fun recognize(dictation:Boolean,ready:()->Unit, complete:(String?)->Unit):Boolean {
        if (Build.VERSION.SDK_INT<31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(owner)) return false
        cancel()
        return runCatching {
            val s=SpeechRecognizer.createOnDeviceSpeechRecognizer(owner)
            engine=s
            fun finish(action:String?) {
                if (engine!==s) return
                cancel()
                complete(action)
            }
            s.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(params:Bundle?) { if (engine===s) ready() }
                override fun onResults(results:Bundle?) {
                    val line=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    finish(line)
                }
                override fun onError(error:Int) = finish(null)
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB:Float) {}
                override fun onBufferReceived(buffer:ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults:Bundle?) {}
                override fun onEvent(eventType:Int,params:Bundle?) {}
            })
            s.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,if (CallStore(owner).tamil) "ta-IN" else "en-IN")
                SpeechProfile.configure(this,owner.getSharedPreferences("MainActivity",0),true)
                if (!dictation && Build.VERSION.SDK_INT>=33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                    ArrayList(DeviceRules.labels.map { "tap $it" }+listOf("scroll up","scroll down","search for")))
            })
            handler.postDelayed({ finish(null) },if(dictation) 30000L else 12000L)
            true
        }.getOrElse { cancel(); false }
    }
}
