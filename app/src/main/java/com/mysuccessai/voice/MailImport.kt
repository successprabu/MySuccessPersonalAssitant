package com.mysuccessai.voice

import org.json.JSONArray
import java.net.*

data class Imported(val id: String,val title: String,val body: String,val time: Long,val address: String,val subject: String,val thread:String="")
object MailImport {
    fun parse(raw: String): List<Imported> {
        val array = JSONArray(raw)
        return (0 until minOf(20,array.length())).mapNotNull { i ->
            val m = array.getJSONObject(i)
            val address = m.optString("address").takeIf { it.matches(Regex("""[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+""")) }.orEmpty()
            val subject = m.optString("subject").replace(Regex("[\\r\\n]")," ").take(160)
            val title = m.optString("sender").take(100)
            val body = (subject+"\n"+m.optString("text")).trim().take(3500)
            if (body.isEmpty() || OfficeRules.sensitive(title+"\n"+body)) null
            else Imported(m.getString("id"),title,body,m.getLong("time"),address,subject,m.optString("thread"))
        }
    }
    fun load(code:String)=parse(fetch(code,"/unread"))
    fun sent(code:String)=parse(fetch(code,"/sent"))
    fun checkThread(code:String,thread:String,anchor:String):String {
        require(listOf(thread,anchor).all { it.matches(Regex("[a-f0-9]{1,32}")) })
        return fetch(code,"/thread/$thread/$anchor")
    }
    private fun fetch(code:String,path:String):String {
        val c = URL("http://127.0.0.1:18765$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = 5000
            c.readTimeout = 20000
            c.setRequestProperty("Authorization","Bearer $code")
            require(c.responseCode == 200 && c.contentLength in 2..1000000)
            val bytes = ByteArray(c.contentLength)
            java.io.DataInputStream(c.inputStream).use { it.readFully(bytes) }
            return String(bytes,Charsets.UTF_8)
        } finally { c.disconnect() }
    }
}
