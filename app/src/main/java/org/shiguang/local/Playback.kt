package org.shiguang.local

import android.content.Context
import android.media.*
import android.net.Uri
import android.view.SurfaceHolder
import android.widget.Toast
import androidx.compose.runtime.*
import kotlin.math.abs

class Playback(val context:Context,val lib:Library, private val service:PlaybackService) {
    val timer get()=service.timer
    private var mp:MediaPlayer?=null
    private var decoder:Wma?=null
    private var surface:SurfaceHolder?=null
    private val audio=context.getSystemService(AudioManager::class.java)
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(mediaAttributes())
        .setOnAudioFocusChangeListener { if(it<0) pause() }.build()
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(lib.position(lib.current))
        private set
    var aspect by mutableFloatStateOf(16f/9)
        private set
    var error by mutableStateOf("")
    private var seeking=false
    private var saved=position
    private var ready=false
    private var seekWhenReady=false
    fun message(text:String) { Toast.makeText(context,text,Toast.LENGTH_SHORT).show() }
    // Some vendor players jump to the previous keyframe when a Surface changes.
    // Retain the last timeline position across both sides of the transition.
    private var surfacePoint:Long?=null
    fun detach(holder:SurfaceHolder) {
        if(surface!==holder) return
        surface=null
        if(lib.item?.video!=true) return
        if(ready) {
            update()
            surfacePoint=position
        }
        runCatching { mp?.setDisplay(null) }
    }
    fun display(holder:SurfaceHolder) {
        if(surface===holder)return
        surface=holder
        if(lib.item?.video!=true)return
        val restore=surfacePoint ?: position
        surfacePoint=null
        runCatching { mp?.setDisplay(holder) }
        if(ready && restore>0)seek(restore)
    }
    private fun update() {
        if(!ready || seeking) return
        val now=decoder?.position ?: runCatching { mp?.currentPosition?.toLong() }.getOrNull() ?: return
        position=now.coerceAtLeast(0)
        if(surface==null && lib.item?.video==true && surfacePoint!=null) {
            if(position+500 < surfacePoint!!) {
                val target=surfacePoint!!
                surfacePoint=null
                seek(target)
            } else surfacePoint=position
        }
    }
    fun tick() {
        if(playing) {
            update()
            if(abs(position-saved)>=1900) save()
        }
    }
    private fun save() { saved=position;lib.savePoint(position) }
    fun checkpoint() { update();save() }
    fun pause() {
        if(playing) {
            decoder?.playing=false
            if(ready) runCatching { if(mp?.isPlaying==true)mp?.pause() }
            update()
        }
        playing=false
        save()
        audio.abandonAudioFocusRequest(focus)
        service.changed()
    }
    private fun clear() {
        val old=mp
        mp=null
        old?.release()
        decoder?.release()
        decoder=null
        loading=false
        seeking=false
        ready=false
        surfacePoint=null
        seekWhenReady=false
        playing=false
        error=""
    }
    fun dispose() {pause();clear()}
    private fun fail(text:String) {
        save(); clear()
        audio.abandonAudioFocusRequest(focus)
        error=text
        service.changed()
    }
    private fun finish() {
        // A completion callback may already be queued when the timer pauses playback.
        timer.refresh()
        val advance=playing
        clear()
        position=0
        save()
        if(advance && lib.order.indexOf(lib.current) in 0 until lib.order.lastIndex) change(1)
        else {
            audio.abandonAudioFocusRequest(focus)
            service.changed()
            if(advance)message("队列播放完毕")
        }
    }
    fun choose(id:Int,ids:List<Int>?=null,mode:Int=lib.mode,start:Boolean=true) {
        if(lib.byId(id)==null) return
        dispose()
        lib.current=id
        if(ids!=null) {lib.queue=ids.distinct();lib.reorder(mode)}
        position=lib.position(id)
        if(position >= (lib.item?.length?.takeIf{it>0} ?: Long.MAX_VALUE)) position=0
        saved=position
        lib.remember()
        if(start) play()
        service.changed()
    }
    fun change(step:Int) {
        val id=lib.order.getOrNull(lib.order.indexOf(lib.current)+step)
        if(id==null) {message(if(step<0)"已经是第一项" else "已到队尾");return}
        choose(id)
    }
    fun enqueue(id:Int) {
        if(id in lib.queue) return message("已在播放队列中")
        if(lib.current==0) choose(id,listOf(id),start=false)
        else {
            lib.queue=if(lib.mode==2) listOf(id)+lib.queue else lib.queue+id
            lib.order=lib.order+id
            lib.saveSession()
        }
        message("已加入播放队列")
    }
    fun remove(id:Int) {
        val index=lib.order.indexOf(id)
        val wasPlaying=playing
        lib.queue=lib.queue-id
        lib.order=lib.order-id
        if(lib.current==id) {
            if(lib.order.isEmpty()){dispose();lib.current=0;position=0}
            else choose(lib.order[index.coerceIn(0,lib.order.lastIndex)],start=wasPlaying)
        }
        lib.saveSession()
        service.changed()
    }
    private fun resetSpeed() {
        lib.speed=1f;lib.saveSession()
        message("设备不支持该倍速，已恢复 1.0×")
    }
    private fun applyRate(p:MediaPlayer) {
        runCatching {
            p.playbackParams=PlaybackParams().allowDefaults().setSpeed(lib.speed).setPitch(1f)
        }.onFailure {
            resetSpeed()
            runCatching {p.playbackParams=PlaybackParams().allowDefaults().setSpeed(1f)}
        }
    }
    fun setSpeed(v:Float) {
        lib.speed=v; lib.saveSession()
        service.changed()
        decoder?.speed=v
        if(playing && ready && !seeking)mp?.let(::applyRate)
    }
    fun seek(ms:Long) {
        surfacePoint=null
        position=ms.coerceIn(0,lib.item?.length?.takeIf{it>0}?:Long.MAX_VALUE)
        save()
        decoder?.jump(position)
        service.changed()
        if(mp!=null && !ready) seekWhenReady=true
        if(ready)mp?.let{
            seeking=true
            runCatching { it.seekTo(position,MediaPlayer.SEEK_CLOSEST) }.onFailure {seeking=false;message("此文件暂不支持定位")}
        }
    }
    fun toggle() { if(playing)pause() else play() }
    private fun startSystem(p:MediaPlayer) {
        if(playing && !seeking) runCatching {p.start();applyRate(p)}
            .onFailure {fail("系统无法播放该文件，请检查格式与编码")}
    }
    private fun play() {
        val item=lib.item ?:return
        timer.refresh()
        if(item.video && !service.visible) return
        if(item.uri.startsWith("file:") && !canBrowse(context)) {
            fail("本机文件访问权限已关闭。请重新授权，或用系统文件选择器重新选取该文件。")
            return
        }
        if(!item.video && !service.beginAudio())return
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            service.changed()
            return message("无法获取音频焦点")
        }
        playing=true
        service.changed()
        error=""
        if(decoder!=null) {decoder?.playing=true;return}
        if(ready) {mp?.let(::startSystem);return}
        if(loading)return
        loading=true
        val uri=Uri.parse(item.uri)
        if(item.wma) {
            decoder=Wma(context,uri,position,lib.speed,{ len->
                lib.length(item.id,len);loading=false;ready=true;service.changed()
            },::finish,::fail,::resetSpeed).also {it.launch()}
            return
        }
        runCatching {
            val p=MediaPlayer()
            mp=p
            p.setAudioAttributes(mediaAttributes())
            if(item.video) p.setDisplay(surface)
            p.setOnVideoSizeChangedListener { player,w,h-> if(player===mp && h>0 && w>0)aspect=w.toFloat()/h }
            p.setOnCompletionListener {if(it===mp)finish()}
            p.setOnErrorListener { player,_,_->if(player===mp)fail("无法播放，请检查文件权限或系统是否支持该格式");true}
            p.setOnSeekCompleteListener {
                if(it===mp){seeking=false;startSystem(it)}
            }
            p.setOnPreparedListener {
                if(it===mp){
                    ready=true;loading=false
                    lib.length(item.id,it.duration.toLong())
                    service.changed()
                    if(position>0 || seekWhenReady)seek(position)
                    if(!seeking)startSystem(it)
                }
            }
            p.setDataSource(context,uri)
            p.prepareAsync()
        }.onFailure {fail("文件已移动或读取授权失效，请重新导入")}
    }
}

