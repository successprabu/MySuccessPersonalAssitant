package com.mysuccessai.voice

import java.io.File
import java.net.URL
import java.nio.file.Files

fun main(args:Array<String>) {
    val dir=Files.createTempDirectory("downloads").toFile()
    try {
        val m=ModelDownload.models.first()
        check(ModelDownload.trusted(URL(m.url)))
        check(ModelDownload.trusted(URL("https://us.aws.cdn.hf.co/file")))
        for(host in listOf("http://huggingface.co","https://evil-hf.co","https://huggingface.co.example.org"))
            check(!ModelDownload.trusted(URL(host)))
        val f=m.partial(dir)
        val data=ByteArray(320000) { it.toByte() }
        var stop=false
        ModelDownload.copy(data.inputStream(),f,0,data.size.toLong(),{stop}) { stop=true }
        val n=f.length().toInt()
        check(n in 1 until data.size)
        ModelDownload.copy(data.inputStream(n,data.size-n),f,n.toLong(),data.size.toLong(),{false}) {}
        check(f.readBytes().contentEquals(data))
        check(runCatching { ModelDownload.copy(data.inputStream(),f,0,400000,{false}) {} }.isFailure)
        ModelDownload.copy("abc".byteInputStream(),f,0,3,{false}) {}
        val sample=m.copy(bytes=3,hash="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        check(ModelDownload.verified(f,sample))
        ModelDownload.fetch(sample,f,{false}) { error("A completed download must never restart") }
        check(ModelDownload.verified(f,sample))
        f.writeText("bad")
        check(!ModelDownload.verified(f,sample))
        if(args.isNotEmpty()) for(model in ModelDownload.models) {
            val real=File(args.first(),model.repo+".task")
            check(ModelDownload.verified(real,model) && ModelDownload.bundle(real))
            println("Verified "+model.label)
        }
    } finally { dir.deleteRecursively() }
    println("Download checks passed")
}
