package com.mysuccessai.voice

import android.content.*
import android.os.Build
import android.speech.RecognizerIntent

object SpeechProfile {
    fun configure(intent:Intent,prefs:SharedPreferences,offline:Boolean) {
        if (prefs.getBoolean("longPause",false)) {
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,2800L)
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,2100L)
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,3000L)
        }
        if (offline && Build.VERSION.SDK_INT>=34 && prefs.getBoolean("mixed",false)) {
            val languages=arrayListOf("en-IN","ta-IN")
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION,true)
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,languages)
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,languages)
        }
    }
}
