package com.mysuccessai.voice

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection

internal data class PhoneModel(val id:String, val repo:String, val revision:String, val bytes:Long, val hash:String) {
    val url get()="https://huggingface.co/litert-community/$repo/resolve/$revision/${repo}_multi-prefill-seq_q8_ekv1280.task"
    val label get()=repo.removeSuffix("-Instruct")+" · ${(bytes+999999)/1000000} MB"
    fun installed(dir:File)=File(dir,"$id.task")
    fun partial(dir:File)=File(dir,"$id-part.task")
}

internal object ModelDownload {
    val models=listOf(
        PhoneModel("smol","SmolLM-135M-Instruct","dc3dd0de20bff7695054b9918a7e54214ef30c37",166754726,
            "6987dce5ac4f71032b070cf13412a5de0e49c04d271a053fc7d9d59a0dc104e9"),
        PhoneModel("qwen","Qwen2.5-0.5B-Instruct","49bfd323c25c9dae2118906e1f3ffd16e0729b13",546660344,
            "e608953f169aeb1bd7b9155fec2559825e08453fc209b84eda3a781ed0452fd2")
    )

    fun bundle(file:File)=ZipFile(file).use { zip ->
        (zip.getEntry("llm.tflite")!=null && zip.getEntry("tokenizer.model")!=null) ||
            (zip.getEntry("TF_LITE_PREFILL_DECODE")!=null && zip.getEntry("TOKENIZER_MODEL")!=null)
    }

    fun verified(file:File,m:PhoneModel):Boolean {
        if (file.length()!=m.bytes) return false
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf=ByteArray(128*1024)
            while(true) {
                val n=input.read(buf)
                if(n<0) break
                digest.update(buf,0,n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }==m.hash
    }

    fun trusted(url:URL)=url.protocol=="https" && url.userInfo==null && url.port in listOf(-1,443) &&
        (url.host=="huggingface.co" || url.host.endsWith(".huggingface.co") || url.host.endsWith(".hf.co"))

    fun fetch(m:PhoneModel,file:File,paused:()->Boolean,progress:(Long)->Unit) {
        if(file.length()>m.bytes) file.delete()
        val offset=file.length()
        if(offset==m.bytes || paused()) return
        var url=URL(m.url)
        repeat(6) {
            if(!trusted(url)) throw IOException("Untrusted redirect")
            val c=url.openConnection() as HttpsURLConnection
            try {
                c.instanceFollowRedirects=false
                c.connectTimeout=15000
                c.readTimeout=25000
                c.useCaches=false
                c.setRequestProperty("Accept-Encoding","identity")
                if(offset>0) c.setRequestProperty("Range","bytes=$offset-")
                val code=c.responseCode
                if(code in listOf(301,302,303,307,308)) {
                    url=URL(url,c.getHeaderField("Location") ?: throw IOException())
                    return@repeat
                }
                if(code!=200 && code!=206) throw IOException("HTTP $code")
                if(code==206 && c.getHeaderField("Content-Range")!="bytes $offset-${m.bytes-1}/${m.bytes}")
                    throw IOException("Invalid range")
                val start=if(code==206) offset else 0L
                if(c.contentLengthLong>=0 && c.contentLengthLong!=m.bytes-start) throw IOException("Wrong size")
                if(file.parentFile!!.usableSpace<m.bytes-start+64000000) throw IOException("Storage")
                if(paused()) return
                c.inputStream.use { copy(it,file,start,m.bytes,paused,progress) }
                return
            } finally { c.disconnect() }
        }
        throw IOException("Too many redirects")
    }

    fun copy(input:InputStream,file:File,start:Long,total:Long,paused:()->Boolean,progress:(Long)->Unit) {
        require(start==0L || start==file.length())
        var size=start
        java.io.FileOutputStream(file,start>0).use { out ->
            val buf=ByteArray(128*1024)
            while(size<total && !paused()) {
                val n=input.read(buf,0,minOf(buf.size.toLong(),total-size).toInt())
                if(n<0) throw IOException("Interrupted")
                out.write(buf,0,n)
                size+=n
                progress(size)
            }
        }
    }
}
