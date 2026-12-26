package com.leaf.reader

import android.app.*
import android.content.*
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.*
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// The application, not the composable or Activity, owns the live reading session.
object Player {
    const val OPEN = "com.leaf.reader.PLAYER"
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    lateinit var app: Context
    private val store by lazy { app.getSharedPreferences("reading",Context.MODE_PRIVATE) }
    var history by mutableStateOf(emptyList<Progress>())
    var shelf by mutableStateOf(emptyList<Progress>())
    var prefs by mutableStateOf(Preferences())
    var active by mutableStateOf<Session?>(null)
    var timer by mutableIntStateOf(0)
    var service: ListeningService?=null
    val speaker by lazy { Speaker(app) { service?.pause() } }
    val chinese by lazy {
        SimplifiedChinese { name -> app.assets.open("opencc/"+name).bufferedReader().use { it.readText() } }
    }
    private val loader by lazy { Browser(app,scope,{},{},{},{},{},{}) }

    fun init(context: Context) {
        if (::app.isInitialized) return
        app=context.applicationContext
        prefs=runCatching { Json.decodeFromString<Preferences>(store.getString("prefs",null)!!) }.getOrDefault(Preferences())
        history=runCatching { Json.decodeFromString<List<Progress>>(store.getString("history",null)!!) }.getOrDefault(emptyList())
        shelf=runCatching { Json.decodeFromString<List<Progress>>(store.getString("shelf",null)!!) }.getOrDefault(emptyList())
        if ((history+shelf).any { isXswChapter(it.url) }) scope.launch {
            val converter=withContext(Dispatchers.Default) { chinese }
            val recent=history.map(converter::progress)
            val books=shelf.map(converter::progress)
            if(recent!=history) writeHistory(recent)
            if(books!=shelf) writeShelf(books)
        }
    }

    fun attach(page: Chapter, point: Progress?): Session {
        detach(false)
        val s=Session(page,point,scope,loader::fetch,{secure(it) && origin(it)==origin(page.url)},{
            val cm=app.getSystemService(ConnectivityManager::class.java)
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
        })
        active=s
        runCatching { app.startService(Intent(app,ListeningService::class.java).setAction("attach")) }
        return s
    }

    fun detach(shutdown:Boolean=true) {
        val old=active ?: return
        old.position?.let(::save)
        old.cancel()
        service?.end()
        speaker.stopPreview()
        active=null
        if(shutdown) {
            app.stopService(Intent(app,ListeningService::class.java))
            speaker.release()
        }
    }

    fun play(key:String="") {
        val s=active ?: return
        val intent=Intent(app,ListeningService::class.java).setAction("play").putExtra("key",key)
        runCatching { app.startForegroundService(intent) }.onFailure { s.narration.message="请回到应用启动听书" }
    }

    fun save(point:Progress) {
        if (!point.canStore()) return
        writeHistory(history.withProgress(point,true).take(60))
        val updated=shelf.withProgress(point,false)
        if (updated!=shelf) writeShelf(updated)
    }
    fun writeHistory(items:List<Progress>) {
        history=items
        store.edit().putString("history",Json.encodeToString(items)).apply()
    }
    fun writeShelf(items:List<Progress>) {
        shelf=items
        store.edit().putString("shelf",Json.encodeToString(items)).apply()
    }
}

class ListeningService : Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job:Job?=null
    private var sleep:Job?=null
    private lateinit var media:MediaSession
    private lateinit var wake:PowerManager.WakeLock
    private lateinit var notifications:NotificationManager
    private var promoted=false
    private var dismissed=false
    private var owner:Session?=null
    private val speaker get()=Player.speaker
    private val noisy=object:BroadcastReceiver() {
        override fun onReceive(ctx:Context,intent:Intent) { if(intent.action==AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause() }
    }
    private val open by lazy {
        PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).setAction(Player.OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
    }
    override fun onBind(intent:Intent?)=null
    override fun onCreate() {
        super.onCreate()
        Player.init(this)
        Player.service=this
        notifications=getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("audio","听书控制",NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false); setSound(null,null)
        })
        wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"LeafReader:Listening")
        wake.setReferenceCounted(false)
        val filter=IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT>=33) registerReceiver(noisy,filter,RECEIVER_NOT_EXPORTED) else registerReceiver(noisy,filter)
        media=MediaSession(this,"叶读").apply {
            setSessionActivity(open)
            setCallback(object:MediaSession.Callback(){
                override fun onPlay() { Player.play() }
                override fun onPause() { pause() }
                override fun onStop() { end() }
                override fun onCustomAction(action:String,extras:Bundle?) { if(action=="stop") end() }
                override fun onSkipToNext() { move(1) }
                override fun onSkipToPrevious() { move(-1) }
            })
        }
    }

    override fun onStartCommand(intent:Intent?, flags:Int, startId:Int):Int {
        val s=Player.active
        if(s==null) { stopSelf(); return START_NOT_STICKY }
        owner=s
        if(intent?.action=="attach") dismissed=false
        when(intent?.action) {
            "play" -> play(intent.getStringExtra("key").orEmpty())
            "pause" -> pause()
            "stop" -> end()
            "next" -> move(1)
            "previous" -> move(-1)
            else -> publish()
        }
        return START_NOT_STICKY
    }

    private fun command(action:String):PendingIntent {
        val i=Intent(this,ListeningService::class.java).setAction(action)
        return if(action=="play") PendingIntent.getForegroundService(this,0,i,PendingIntent.FLAG_IMMUTABLE)
        else PendingIntent.getService(this,0,i,PendingIntent.FLAG_IMMUTABLE)
    }

    fun publish() {
        val s=owner ?: return
        if (dismissed || s !== Player.active) return
        val playing=s.narration.playing
        val name=s.first.book.ifEmpty { s.first.title }
        val title=s.current.title
        val actions=PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        media.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,name).putString(MediaMetadata.METADATA_KEY_ALBUM,"叶读").build())
        media.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(if(playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN,if(playing) 1f else 0f)
            .addCustomAction("stop","结束",android.R.drawable.ic_menu_close_clear_cancel).build())
        media.isActive=true
        val notice=Notification.Builder(this,"audio")
            .setSmallIcon(R.drawable.ic_listening).setContentTitle(title).setContentText(name)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(android.R.drawable.ic_media_previous,"上一段",command("previous"))
            .addAction(if(playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if(playing) "暂停" else "播放",command(if(playing)"pause" else "play"))
            .addAction(android.R.drawable.ic_media_next,"下一段",command("next"))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"结束",command("stop"))
            .setStyle(Notification.MediaStyle().setMediaSession(media.sessionToken).setShowActionsInCompactView(0,1,2)).build()
        if(playing && !promoted) {
            startForeground(71,notice)
            promoted=true
        } else notifications.notify(71,notice)
    }

    private fun play(request:String) {
        val s=owner ?: return
        val n=s.narration
        val items=rows(s.segments,Player.prefs.gentle)
        val key=request.ifEmpty { n.activeKey }
        val row=items.find { it.key==key } ?: items.find {
            it.chapter.key==s.current.key && it.index >= (s.position?.paragraph ?: 0)
        } ?: items.firstOrNull() ?: return
        halt()
        dismissed=false
        speaker.stopPreview()
        n.start(row.key)
        publish()
        wake.acquire(30*60*1000L)
        job=scope.launch {
            try {
                if (!speaker.awaitReady()) {
                    n.message="请检查系统中文语音设置"
                    return@launch
                }
                n.run(s,speaker,{ Player.prefs }) { currentKey ->
                    val current=rows(s.segments,Player.prefs.gentle).firstOrNull { it.key==currentKey } ?: return@run
                    val change=s.current.key!=current.chapter.key
                    s.current=current.chapter
                    val i=current.index.coerceAtLeast(0)
                    s.position=Progress(s.bookId,s.first.book.ifEmpty { s.first.title },s.current.title,
                        s.current.url,i,s.current.lines[i].hashCode(),0)
                    Player.save(s.position!!)
                    if(change) publish()
                    wake.acquire(30*60*1000L)
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { n.message="朗读失败，请重新选择音色" }
            finally { if(isActive) { n.pause(); releaseAudio(); publish() } }
        }
    }

    fun move(delta:Int) {
        val s=owner ?: return
        val items=rows(s.segments,Player.prefs.gentle)
        val idx=items.indexOfFirst { it.key==s.narration.activeKey }.takeIf { it>=0 } ?:
            items.indexOfFirst { it.chapter==s.current && it.index==(s.position?.paragraph ?: 0) }
        items.getOrNull(idx+delta)?.let { Player.play(it.key) }
    }
    fun schedule(minutes:Int) {
        sleep?.cancel()
        Player.timer=minutes
        if(minutes>0) sleep=scope.launch {
            while(Player.timer>0) { delay(60000); Player.timer-- }
            pause()
        }
    }
    private fun releaseAudio() {
        speaker.stop()
        if(wake.isHeld) wake.release()
    }
    private fun halt() {
        owner?.narration?.pause()
        job?.cancel()
        job=null
        releaseAudio()
    }
    fun pause() { halt(); publish() }
    fun end() {
        dismissed=true
        halt()
        speaker.stopPreview()
        schedule(0)
        owner?.narration?.stop()
        media.isActive=false
        if(promoted) stopForeground(STOP_FOREGROUND_REMOVE)
        promoted=false
        notifications.cancel(71)
    }
    override fun onTaskRemoved(rootIntent:Intent?) {
        if(owner?.narration?.playing!=true) stopSelf()
    }
    override fun onDestroy() {
        end()
        unregisterReceiver(noisy)
        media.release()
        scope.cancel()
        if(Player.service===this) Player.service=null
        super.onDestroy()
    }
}
