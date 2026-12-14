package org.shiguang.local

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import androidx.core.content.ContextCompat
import org.shiguang.local.R.drawable as D

/** The service is bound while the UI exists and independently started for audio. */
class PlaybackService : Service() {
    inner class Local : Binder() { val owner get() = this@PlaybackService }
    private val local=Local()
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var session:MediaSession
    lateinit var player:Playback
        private set
    val timer=SleepTimer(handler,{ if(!closing)PlayerWidgets.publish(player) }) {
        if(player.playing) {
            player.pause()
            if(visible)player.message("定时结束，已暂停播放")
        }
    }
    var visible=false
    private var foreground=false
    private var closing=false
    private var paused=false
    private var lastSync=0L
    private val channel="local-playback"
    private val notificationId=110
    // Some media panels use the raw drawable, others prefer a display bitmap.
    private val mediaIcon by lazy {
        val size=256
        Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888).also { bitmap ->
            val mark=requireNotNull(getDrawable(D.ic_media_white))
            mark.setBounds(16,16,size-16,size-16)
            mark.draw(Canvas(bitmap))
        }
    }
    private val wake by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Shiguang:localAudio").apply { setReferenceCounted(false) }
    }
    private val noisy=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?) { player.pause() }
    }
    private val controls=object:MediaSession.Callback(){
        override fun onPlay() { if(!player.playing)player.toggle() }
        override fun onPause() { player.pause() }
        override fun onStop() { stopAudio() }
        override fun onSkipToNext() { player.change(1) }
        override fun onSkipToPrevious() { player.change(-1) }
        override fun onSeekTo(pos:Long) { player.seek(pos) }
    }
    private val openApp by lazy {
        PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
    }
    override fun onCreate(){
        super.onCreate()
        player=Playback(applicationContext,Library(this),this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,"音频播放",NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null,null)
                setShowBadge(false)
            })
        session=MediaSession(this,"拾光").apply {
            setCallback(controls,handler)
            setSessionActivity(openApp)
        }
        ContextCompat.registerReceiver(this,noisy,IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),ContextCompat.RECEIVER_NOT_EXPORTED)
        PlayerWidgets.publish(player)
    }
    override fun onBind(intent:Intent)=local
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        when(intent?.action) {
            PlayerWidgets.TOGGLE,PlayerWidgets.NEXT,PlayerWidgets.PREVIOUS->{
                // A widget can restart the service after its paused timeout.
                if(beginAudio()) {
                    when(intent.action) {
                        PlayerWidgets.TOGGLE->player.toggle()
                        PlayerWidgets.NEXT->player.change(1)
                        PlayerWidgets.PREVIOUS->player.change(-1)
                    }
                    changed()
                }
            }
            "play"->controls.onPlay()
            "pause"->controls.onPause()
            "next"->controls.onSkipToNext()
            "previous"->controls.onSkipToPrevious()
            "stop"->controls.onStop()
        }
        if(!foreground)stopSelfResult(startId)
        return START_NOT_STICKY
    }
    // Enter foreground before requesting audio focus, including on Android 15+.
    fun beginAudio():Boolean {
        if(foreground)return true
        return try {
            val n=notification()
            startForegroundService(Intent(this,PlaybackService::class.java))
            startForeground(notificationId,n)
            foreground=true
            session.isActive=true
            true
        } catch(e:RuntimeException){
            android.util.Log.e("Shiguang","Cannot start foreground audio",e)
            stopSelf()
            player.message("请回到拾光页面再开始播放")
            false
        }
    }
    private fun action(id:Int,title:String,command:String):Notification.Action {
        val send=PendingIntent.getService(this,0,Intent(this,PlaybackService::class.java)
            .setAction(command),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,id),title,send).build()
    }
    private fun notification():Notification {
        val row=player.lib.item
        return Notification.Builder(this,channel).setSmallIcon(D.ic_media_white)
            .setLargeIcon(mediaIcon)
            .setContentTitle(row?.title ?: "拾光")
            .setContentText("${row?.ext.orEmpty()}  ·  ${speed(player.lib.speed)}")
            .setContentIntent(openApp).setShowWhen(false).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOngoing(player.playing)
            .setDeleteIntent(PendingIntent.getService(this,1,Intent(this,PlaybackService::class.java)
                .setAction("stop"),PendingIntent.FLAG_IMMUTABLE))
            .addAction(action(D.ic_skip_back,"上一项","previous"))
            .addAction(if(player.playing)action(D.ic_pause,"暂停","pause") else action(D.ic_play,"播放","play"))
            .addAction(action(D.ic_skip_forward,"下一项","next"))
            .addAction(action(D.ic_x,"停止","stop"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2))
            .build()
    }
    private fun syncState(){
        val state=if(player.playing)PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions=PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(state,player.position,if(player.playing)player.lib.speed else 0f).build())
        lastSync=SystemClock.elapsedRealtime()
    }
    private val timeout=Runnable {if(!player.playing)stopAudio()}
    private val renew=object:Runnable{
        override fun run(){
            if(foreground && player.playing) {
                wake.acquire(10*60*1000L)
                handler.postDelayed(this,9*60*1000L)
            }
        }
    }
    private val ticker=object:Runnable{
        private var lastWidget=0L
        override fun run(){
            if(!player.playing)return
            player.tick()
            val now=SystemClock.elapsedRealtime()
            if(now-lastWidget>=4000L && getSystemService(PowerManager::class.java).isInteractive) {
                PlayerWidgets.publish(player)
                lastWidget=now
            }
            if(foreground && SystemClock.elapsedRealtime()-lastSync>5000)syncState()
            handler.postDelayed(this,250)
        }
    }
    private val render=Runnable {
        PlayerWidgets.publish(player)
        handler.removeCallbacks(ticker)
        if(player.playing)handler.postDelayed(ticker,250)
        val row=player.lib.item
        if(foreground && (row==null || row.video || player.error.isNotEmpty())){
            endForeground()
        } else if(foreground && row!=null) {
            if(player.playing){
                paused=false
                handler.removeCallbacks(timeout)
                if(!wake.isHeld)renew.run()
            } else if(!paused) {
                paused=true
                releaseWake()
                // Keep controls available briefly for lock-screen resume, never indefinitely.
                handler.postDelayed(timeout,180000L)
            }
            session.setMetadata(MediaMetadata.Builder()
                .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON,mediaIcon)
                .putString(MediaMetadata.METADATA_KEY_TITLE,row.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,"拾光 · ${row.ext} · ${speed(player.lib.speed)}")
                .putLong(MediaMetadata.METADATA_KEY_DURATION,row.length).build())
            syncState()
            startForeground(notificationId,notification())
        }
    }
    // Coalesce synchronous pause/clear/play transitions so a track change never
    // drops the existing foreground service while the app is in the background.
    fun changed(){
        if(closing)return
        handler.removeCallbacks(render)
        handler.post(render)
    }
    private fun releaseWake(){
        handler.removeCallbacks(renew)
        if(wake.isHeld)wake.release()
    }
    private fun endForeground(){
        handler.removeCallbacks(timeout)
        releaseWake()
        session.setPlaybackState(PlaybackState.Builder()
            .setState(PlaybackState.STATE_STOPPED,player.position,0f).build())
        session.isActive=false
        paused=false
        if(foreground) {
            foreground=false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }
    private fun stopAudio(){
        player.dispose()
        endForeground()
    }
    override fun onTaskRemoved(rootIntent:Intent?) {
        player.checkpoint()
        if(!player.playing)stopAudio()
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        closing=true
        timer.cancel()
        handler.removeCallbacksAndMessages(null)
        player.dispose()
        PlayerWidgets.publish(player)
        releaseWake()
        session.release()
        unregisterReceiver(noisy)
        super.onDestroy()
    }
}
