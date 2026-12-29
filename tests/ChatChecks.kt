package com.mysuccessai.voice

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import java.net.InetSocketAddress

// Run on a development machine with port 11434 free, not on a running Ollama instance.
fun main() {
    val chat = Conversation()
    repeat(6) { chat.remember("q$it","a$it") }
    val body = chat.payload("gemma3:4b", "why?", true)
    val messages = JSONObject(body).getJSONArray("messages")
    check(messages.length() == 10)
    check(messages.getJSONObject(0).getString("content").contains("Tamil"))
    check(messages.getJSONObject(1).getString("content") == "q2")
    check(messages.getJSONObject(8).getString("content") == "a5")
    check(messages.getJSONObject(9).getString("content") == "why?")
    chat.clear()
    check(JSONObject(chat.payload("model","hello",false)).getJSONArray("messages").length() == 2)
    check(runCatching { ChatRequest().send(Mode.CLOUD,body,"") }.isFailure)
    check(runCatching { ChatRequest().send(Mode.PHONE,body,"") }.isFailure)
    val phrases = mapOf(
        "Could you please open WhatsApp?" to "open whatsapp",
        "Take me to YouTube" to "open youtube",
        "Turn down the volume" to "volume down",
        "Wake me up at 7 AM" to "set alarm for 7 am",
        "Give Ravi a call" to "call ravi",
        "கேமரா திறந்து காட்டு" to "கேமரா திற"
    )
    phrases.forEach { (input, expected) ->
        check(Commands.parse(NaturalLanguage.normalize(input)) == Commands.parse(expected))
    }
    val server = HttpServer.create(InetSocketAddress("127.0.0.1",11434),0)
    var code = 200
    server.createContext("/api/chat") { exchange ->
        val valid = exchange.requestMethod == "POST" && exchange.requestHeaders["Authorization"] == null &&
            exchange.requestBody.bufferedReader().readText() == body
        val bytes = """{"message":{"content":"வணக்கம்"}}""".toByteArray()
        exchange.sendResponseHeaders(if (valid) code else 400,bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    try {
        check(ChatRequest().send(Mode.USB,body,"not-for-usb") == "வணக்கம்")
        for (status in listOf(404,429,302)) {
            code = status
            check(runCatching { ChatRequest().send(Mode.USB,body,"") }.exceptionOrNull() is ChatFailure)
        }
        val cancelled = ChatRequest()
        cancelled.cancel()
        check(runCatching { cancelled.send(Mode.USB,body,"") }.exceptionOrNull() is IllegalStateException)
    } finally { server.stop(0) }
    println("Conversation, natural language and mock HTTP checks passed")
}
