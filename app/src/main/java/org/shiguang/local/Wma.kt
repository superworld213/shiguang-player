package org.shiguang.local

import android.content.Context
import android.media.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** The worker owns the decoder and AudioTrack. UI commands never block on decoding. */
class Wma(private val ctx: Context, private val uri: Uri, start: Long, rate: Float,
          private val prepared: (Long) -> Unit, private val finished: () -> Unit,
          private val failed: (String) -> Unit, private val normalSpeed: () -> Unit) {
    companion object {
        fun probe(ctx: Context, uri: Uri): Long {
            System.loadLibrary("shiguang_wma")
            val w=Wma(ctx,uri,0,1f,{},{},{},{})
            val h=ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { w.open(it.fd) }
            if(h==0L)return 0
            return try { w.duration(h) } finally { w.close(h) }
        }
    }
    private external fun open(fd: Int): Long
    private external fun duration(handle: Long): Long
    private external fun read(handle: Long, pcm: ByteArray): Int
    private external fun seek(handle: Long, ms: Long): Boolean
    private external fun close(handle: Long)
    private val main = Handler(Looper.getMainLooper())
    private val request = AtomicLong(if (start > 0) start else -1)
    @Volatile private var stopped = false
    @Volatile var playing = true
    @Volatile var speed = rate
    @Volatile var position = start
        private set
    fun jump(ms: Long) { position = ms; request.set(ms) }
    fun release() { stopped = true }
    private fun notifyUI(block: () -> Unit) { main.post { if (!stopped) block() } }
    fun launch() {
        thread(name="WMA-PCM") {
            var h = 0L
            var output: AudioTrack? = null
            try {
                System.loadLibrary("shiguang_wma")
                h = ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { open(it.fd) }
                check(h != 0L) { "无法解析 WMA，请检查文件是否损坏或受 DRM 保护" }
                val size = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(mediaAttributes())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(44100)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(maxOf(65536, size * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM).build()
                output = track
                val duration = duration(h)
                notifyUI { prepared(duration) }
                val bytes = ByteArray(8192)
                var applied = 1f
                var running = false
                var base = 0L
                var submitted = 0L
                var n = 0
                var offset = 0
                var lastHead = 0L
                var headHigh = 0L
                var eof = false
                while (!stopped) {
                    val target = request.getAndSet(-1)
                    if (target >= 0) {
                        track.pause()
                        track.flush()
                        running = false
                        check(seek(h, target)) { "该 WMA 无法定位，请从头播放" }
                        base = target
                        submitted = 0
                        lastHead = 0
                        headHigh = 0
                        n = 0
                        offset = 0
                        eof = false
                    }
                    if (!playing) {
                        if (running) track.pause()
                        running = false
                        Thread.sleep(20)
                        continue
                    }
                    val wanted = speed
                    if (applied != wanted) {
                        try {
                            track.playbackParams = PlaybackParams().allowDefaults().setPitch(1f).setSpeed(wanted)
                            applied = wanted
                        } catch (_: IllegalArgumentException) {
                            speed = 1f
                            track.playbackParams = PlaybackParams().allowDefaults().setSpeed(1f)
                            applied = 1f
                            notifyUI(normalSpeed)
                        }
                    }
                    if (!running) { track.play(); running = true }
                    val head = track.playbackHeadPosition.toLong() and 0xffffffffL
                    if (head < lastHead) headHigh += 1L shl 32
                    lastHead = head
                    val played = headHigh + head
                    if (request.get() < 0) position = base + played * 1000 / 44100
                    if (eof) {
                        if (played + 32 >= submitted / 4) {
                            check(submitted > 0 || base > 0) { "未能解码 WMA 音频" }
                            notifyUI(finished)
                            break
                        }
                        Thread.sleep(10)
                        continue
                    }
                    if (offset == n) {
                        n = read(h, bytes)
                        check(n >= 0) { "WMA 解码失败，请检查文件" }
                        if (n == 0) { eof = true; continue }
                        offset = 0
                    }
                    val written = track.write(bytes, offset, n-offset, AudioTrack.WRITE_NON_BLOCKING)
                    check(written >= 0) { "系统声音输出失败" }
                    if (written == 0) Thread.sleep(6)
                    else { offset += written; submitted += written }
                }
            } catch (e: Throwable) {
                android.util.Log.e("Shiguang", "WMA playback failed", e)
                notifyUI { failed(if (e is IllegalStateException) e.message ?: "播放失败" else "无法读取 WMA，请重新授权或检查设备兼容性") }
            } finally {
                output?.release()
                if (h != 0L) close(h)
            }
        }
    }
}
fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

