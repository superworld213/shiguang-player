package org.shiguang.local

import android.os.Handler
import android.os.SystemClock
import androidx.compose.runtime.*
import java.util.Locale

internal val timerPresets=listOf(30,60,90,120)

// Keep the timer in total minutes even when media timestamps show hours.
internal fun timerClock(ms:Long):String {
    val seconds=ms.coerceAtLeast(0L)/1000
    return "%02d:%02d".format(Locale.ROOT,seconds/60,seconds%60)
}

/** One countdown per playback service, independent of the track and playback speed. */
class SleepTimer(private val handler:Handler, private val onMinute:()->Unit, private val onFinish:()->Unit) {
    var minutes by mutableIntStateOf(0)
        private set
    var remainingMs by mutableLongStateOf(0L)
        private set
    private var deadline=0L
    private val tick=Runnable { refresh() }

    fun start(durationMinutes:Int) {
        require(durationMinutes>0)
        minutes=durationMinutes
        deadline=SystemClock.elapsedRealtime()+durationMinutes*60_000L
        refresh()
    }

    fun cancel() {
        handler.removeCallbacks(tick)
        deadline=0L
        minutes=0
        remainingMs=0L
        onMinute()
    }

    // Handler delays use uptime. Recheck elapsed time on resume after device sleep.
    fun refresh() {
        if(deadline==0L)return
        handler.removeCallbacks(tick)
        val left=deadline-SystemClock.elapsedRealtime()
        if(left<=0L) {
            cancel()
            onFinish()
            return
        }
        val before=(remainingMs+59999)/60000
        remainingMs=((left+999)/1000)*1000
        if(before!=(remainingMs+59999)/60000)onMinute()
        handler.postDelayed(tick,(left-1)%1000+1)
    }
}
