package com.leaf.reader

import android.content.Context
import android.content.Intent
import android.media.*
import android.os.Handler
import android.os.Looper
import android.speech.tts.*
import android.widget.Toast
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.util.Locale

class Speaker(private val context: Context, private val interrupt: () -> Unit) : Speech {
    private val prefs=context.getSharedPreferences("listening",Context.MODE_PRIVATE)
    private val main=Handler(Looper.getMainLooper())
    private val audio=context.getSystemService(AudioManager::class.java)
    private val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change -> if (change < 0) { interrupt(); stopPreview(); stop() } }.build()
    private var focused=false
    private var engine: TextToSpeech?=null
    private var generation=0
    private var sequence=0L
    private var pending: CompletableDeferred<Boolean>?=null
    var refresh=false
    var engineId=prefs.getString("engine","").orEmpty()
    var voices by mutableStateOf(listOf<Voice>())
    var engines by mutableStateOf(listOf<TextToSpeech.EngineInfo>())
    var selected by mutableStateOf("")
    var rate by mutableFloatStateOf(prefs.getFloat("rate",1f))
    var pitch by mutableFloatStateOf(prefs.getFloat("pitch",1f))
    var status by mutableStateOf("正在准备语音…")
    private var ready by mutableStateOf(false)

    val label get()=selected.ifEmpty { "系统默认" }
    private var preview:Job?=null
    fun chooseEngine(name:String) {
        stopPreview()
        engineId=name
        prefs.edit().putString("engine",name).apply()
        prepare(true)
    }
    fun chooseVoice(voice:Voice) {
        if (engine?.setVoice(voice)==TextToSpeech.SUCCESS) {
            selected=voice.name
            prefs.edit().putString("voice:"+engineId,selected).apply()
            ready=true
        } else Toast.makeText(context,"此音色暂不可用",Toast.LENGTH_SHORT).show()
    }
    fun saveSettings() { prefs.edit().putFloat("rate",rate).putFloat("pitch",pitch).apply() }
    suspend fun awaitReady():Boolean {
        prepare()
        return withTimeoutOrNull(8000) { while (!ready && status=="正在准备语音…") delay(60); ready } ?: false
    }

    fun prepare(force: Boolean=false) {
        if (engine != null && !force) return
        release()
        status="正在准备语音…"
        val token=generation
        engine=TextToSpeech(context.applicationContext,{ result ->
            main.post {
                if (token == generation) configure(result)
            }
        },engineId.ifEmpty { null })
    }

    private fun configure(result: Int) {
        val t=engine ?: return
        engines=t.engines.orEmpty()
        if (result != TextToSpeech.SUCCESS) {
            status="未找到可用语音，请安装中文朗读引擎或更换引擎。"
            return
        }
        t.setAudioAttributes(attributes)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) = finish(id,true)
            @Deprecated("Required by Android")
            override fun onError(id: String) = finish(id,false)
            override fun onError(id: String, code: Int) = finish(id,false)
            override fun onStop(id: String, interrupted: Boolean) = finish(id,false)
        })
        val systemVoice=t.voice?.name
        val supported=t.setLanguage(Locale.SIMPLIFIED_CHINESE) >= 0 || t.setLanguage(Locale.CHINESE) >= 0
        voices=t.voices.orEmpty().filter { it.locale.language in setOf("zh","cmn","yue") &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .distinctBy { it.name }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.country != "CN" }, { it.name }))
        val preferred=prefs.getString("voice:"+engineId,null)
        val voice=voices.firstOrNull { it.name==preferred } ?:
            voices.firstOrNull { it.name==systemVoice } ?: voices.firstOrNull()
        selected=if (voice != null && t.setVoice(voice)==TextToSpeech.SUCCESS) voice.name else ""
        ready=selected.isNotEmpty() || supported
        status=when {
            !ready -> "此引擎没有可用的中文语音，请安装语音数据或更换引擎。"
            voices.isEmpty() -> "系统默认中文音色 · 引擎未提供其他选项"
            else -> "可用中文音色 · "+voices.size
        }
    }

    private fun finish(id: String, success: Boolean) {
        main.post { if (id == sequence.toString()) pending?.complete(success) }
    }

    override suspend fun say(text: String): Boolean {
        if (!ready) return false
        if (!focused) focused=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!focused) return false
        val t=engine ?: return false
        val id=++sequence
        val result=CompletableDeferred<Boolean>()
        pending=result
        t.setSpeechRate(rate)
        t.setPitch(pitch)
        try {
            if (t.speak(text,TextToSpeech.QUEUE_FLUSH,null,id.toString()) != TextToSpeech.SUCCESS) return false
            return withTimeoutOrNull(30000L+text.length*650L) { result.await() } == true
        } finally {
            if (sequence==id) {
                pending=null
                if (!result.isCompleted) t.stop()
            }
        }
    }

    override fun stop() {
        sequence++
        pending?.complete(false)
        pending=null
        engine?.stop()
        if (focused) audio.abandonAudioFocusRequest(focus)
        focused=false
    }

    fun release() {
        generation++
        stop()
        engine?.shutdown()
        engine=null
        ready=false
        voices=emptyList()
        selected=""
    }

    fun launchSettings(install: Boolean) {
        stop()
        val intent=if (install) Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            if (engineId.isNotEmpty()) setPackage(engineId)
        } else Intent("com.android.settings.TTS_SETTINGS")
        refresh=true
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            if (install) launchSettings(false) else {
                refresh=false
                Toast.makeText(context,"此设备未提供该入口，请在系统设置中搜索「文字转语音」",Toast.LENGTH_LONG).show()
            }
        }
    }


    fun stopPreview() {
        val current=preview ?: return
        preview=null
        current.cancel()
        stop()
    }

    fun audition() {
        Player.service?.pause()
        stopPreview()
        preview=Player.scope.launch {
            try {
                if(!awaitReady() || !say("夜深了，渡口的灯忽然亮了。是谁，在门外敲了三下？"))
                    Toast.makeText(context,"请检查系统中文语音设置",Toast.LENGTH_SHORT).show()
            } finally {
                if(isActive) { stop(); preview=null }
            }
        }
    }
}
