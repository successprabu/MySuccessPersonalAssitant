package com.mysuccessai.voice

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.util.Locale

enum class Mode(val title: String, val model: String) {
    PHONE("Phone commands", ""),
    USB("Laptop • Ollama", "gemma3:4b"),
    CLOUD("Ollama Cloud", "gemma4:31b")
}

class Conversation {
    private val turns = mutableListOf<Pair<String, String>>()
    fun clear() = turns.clear()
    fun remember(question: String, reply: String) {
        turns.add(question to reply)
        if (turns.size > 4) turns.removeAt(0)
    }

    fun payload(model: String, question: String, tamil: Boolean): String {
        val messages = JSONArray()
        fun add(role: String, text: String) {
            messages.put(JSONObject().put("role",role).put("content",text))
        }
        val language = if (tamil) "Tamil using Tamil script" else "English"
        add("system", "You are Success, a conversational voice assistant. Respond in $language unless asked otherwise. Understand English, Tamil and Tanglish. Give short, natural spoken answers in plain text, usually under 80 words. You have no live access to devices, mail, calls or contacts. Never claim to perform actions. For phone actions suggest switching to Phone commands.")
        for ((q,a) in turns) {
            add("user",q)
            add("assistant",a)
        }
        add("user",question)
        return JSONObject().put("model",model).put("messages",messages).put("stream",false)
            .put("options",JSONObject().put("num_predict",512)).toString()
    }
}

class ChatRequest {
    @Volatile private var active: HttpURLConnection? = null
    @Volatile private var cancelled = false
    fun cancel() {
        cancelled = true
        active?.let { socket -> Thread { socket.disconnect() }.start() }
    }

    fun send(mode: Mode, body: String, key: String): String {
        require(mode != Mode.PHONE)
        val cloud = mode == Mode.CLOUD
        if (cloud) require(key.isNotBlank())
        val url = URL(if (cloud) "https://ollama.com/api/chat" else "http://127.0.0.1:11434/api/chat")
        val conn = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        active = conn
        try {
            check(!cancelled)
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 90000
            conn.useCaches = false
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type","application/json")
            if (cloud) conn.setRequestProperty("Authorization","Bearer $key")
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) throw ChatFailure(when (code) {
                401,403 -> "Access denied. Check your Ollama credentials."
                404 -> "Model not found. Check the name in AI settings."
                429 -> "Usage limit reached. Try again later."
                else -> "Ollama returned HTTP $code. Check the model and connection."
            })
            val response = conn.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                val out = StringBuilder()
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    if (out.length + n > 262144) throw ChatFailure("Response too long. Try a shorter question.")
                    out.append(buffer,0,n)
                }
                out.toString()
            }
            val answer = JSONObject(response).optJSONObject("message")?.optString("content")?.trim()
            if (answer.isNullOrBlank()) throw ChatFailure("No answer received. Try a different model.")
            return answer.take(3500)
        } finally {
            active = null
            conn.disconnect()
        }
    }
}
class ChatFailure(message: String): Exception(message)

object NaturalLanguage {
    fun normalize(text: String): String = text.lowercase(Locale.ROOT).trim()
        .replace(Regex("[?!.,]+$"),"")
        .replaceFirst(Regex("^(?:hey success,? )?(?:(?:could|would|can) you |i'd like you to |i want to )?(?:please )?"),"")
        .removeSuffix(" please").removeSuffix(" for me")
        .replaceFirst(Regex("^take me to "), "open ")
        .replaceFirst(Regex("^turn (up|down) (?:the )?(?:media )?volume$"), "volume $1")
        .replaceFirst(Regex("^wake me up (?:at|by) "), "set alarm for ")
        .replaceFirst(Regex("^give (.+) a call$"), "call $1")
        .replaceFirst(Regex("^(.+) திறந்து (?:விடு|காட்டு)$"), "$1 திற")
        .replaceFirst(Regex("^(.+) (?:open|ஓபன்) (?:pannunga|பண்ணுங்கள்)$"), "$1 open")
}
