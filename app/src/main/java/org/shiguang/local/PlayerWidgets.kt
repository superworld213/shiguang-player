package org.shiguang.local

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.util.TypedValue.COMPLEX_UNIT_SP
import android.view.View
import android.widget.RemoteViews
import org.shiguang.local.R.drawable as D
import org.shiguang.local.R.id as Id

class StandardWidget : PlayerWidget()
class CompactWidget : PlayerWidget()
class AlbumWidget : PlayerWidget()

// The launcher may request a fresh layout without an Activity or playback service.
open class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) {
        PlayerWidgets.reload(context)
    }
    override fun onAppWidgetOptionsChanged(context:Context,manager:AppWidgetManager,id:Int,options:Bundle) {
        PlayerWidgets.reload(context)
    }
    override fun onDeleted(context:Context,ids:IntArray) { PlayerWidgets.reload(context) }
    override fun onDisabled(context:Context) { PlayerWidgets.reload(context) }
}

enum class WidgetKind(val provider:Class<out PlayerWidget>,val layout:Int,val label:String) {
    STANDARD(StandardWidget::class.java,R.layout.widget_standard,"标准款   4 × 2"),
    COMPACT(CompactWidget::class.java,R.layout.widget_compact,"紧凑款   4 × 1"),
    ALBUM(AlbumWidget::class.java,R.layout.widget_album,"封面款   2 × 2");

    fun component(context:Context)=ComponentName(context,provider)
}

internal object PlayerWidgets {
    const val ENTRY="org.shiguang.local.WidgetEntry"
    const val OPEN="org.shiguang.local.widget."
    const val TOGGLE="widget.toggle"
    const val NEXT="widget.next"
    const val PREVIOUS="widget.previous"
    private const val FLAGS=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    private data class State(
        val item:Item?, val speed:Float, val playing:Boolean, val minutes:Long,
        val position:Long, val error:Boolean
    )
    private var latest:State?=null
    private var installed:Map<WidgetKind,IntArray>?=null
    // Immutable commands shared by every size. No per-tick PendingIntent creation.
    private val commands=mutableMapOf<String,PendingIntent>()

    fun reload(context:Context) {
        val manager=AppWidgetManager.getInstance(context)
        installed=WidgetKind.entries.associateWith {
            manager.getAppWidgetIds(it.component(context))
        }.filterValues { it.isNotEmpty() }
        if(installed.isNullOrEmpty()) {
            commands.clear()
            return
        }
        val state=latest ?: Library(context).run { State(item,speed,false,0,position(current),false) }
        update(context,state,true)
    }

    // Called on the main thread. Retain only value data, never the Service or Activity.
    fun publish(player:Playback) {
        val db=player.lib
        val state=State(db.item,db.speed,player.playing,(player.timer.remainingMs+59999)/60000,
            player.position,player.error.isNotEmpty())
        val previous=latest
        latest=state
        if(installed==null) return reload(player.context)
        if(state==previous || installed.isNullOrEmpty())return
        update(player.context,state,previous?.copy(position=state.position)!=state)
    }

    private fun update(ctx:Context,state:State,full:Boolean) {
        val manager=AppWidgetManager.getInstance(ctx)
        for((kind,ids) in installed.orEmpty()) {
            if(!full && kind==WidgetKind.COMPACT)continue
            runCatching {
                if(Build.VERSION.SDK_INT>=31) {
                    // The host selects a layout for each instance, including after rotation.
                    val large=when(kind) {
                        WidgetKind.STANDARD->SizeF(420f,198f)
                        WidgetKind.COMPACT->SizeF(420f,72f)
                        WidgetKind.ALBUM->SizeF(210f,210f)
                    }
                    val variants=linkedMapOf(large to layout(ctx,kind,state,true).apply { enlarge(ctx,kind) })
                    if(kind!=WidgetKind.COMPACT)variants[SizeF(120f,116f)]=layout(ctx,kind,state,true)
                    variants[SizeF(100f,24f)]=layout(ctx,WidgetKind.COMPACT,state,true)
                    manager.updateAppWidget(ids,RemoteViews(variants))
                } else {
                    val views=layout(ctx,kind,state,full)
                    if(full)manager.updateAppWidget(ids,views)
                    else manager.partiallyUpdateAppWidget(ids,views)
                }
            }.onFailure { android.util.Log.w("Shiguang","Widget update failed",it) }
        }
    }

    private fun layout(ctx:Context,kind:WidgetKind,s:State,full:Boolean):RemoteViews {
        val views=RemoteViews(ctx.packageName,kind.layout)
        if(full)views.bind(ctx,kind,s)
        val length=s.item?.length ?: 0L
        if(kind!=WidgetKind.COMPACT) {
            val percent=if(length>0)(s.position.coerceIn(0L,length)*1000/length).toInt() else 0
            views.setProgressBar(Id.widget_progress,1000,percent,false)
        }
        if(kind==WidgetKind.STANDARD) {
            views.setTextViewText(Id.widget_position,clock(s.position))
            views.setTextViewText(Id.widget_length,clock(length))
        }
        return views
    }

    @androidx.annotation.RequiresApi(31)
    private fun RemoteViews.enlarge(ctx:Context,kind:WidgetKind) {
        fun square(id:Int,side:Float) {
            setViewLayoutWidth(id,side,COMPLEX_UNIT_DIP)
            setViewLayoutHeight(id,side,COMPLEX_UNIT_DIP)
        }
        fun padding(id:Int,h:Int,v:Int) {
            val density=ctx.resources.displayMetrics.density
            val x=(h*density).toInt()
            val y=(v*density).toInt()
            setViewPadding(id,x,y,x,y)
        }
        val standard=kind==WidgetKind.STANDARD
        val slim=kind==WidgetKind.COMPACT
        setTextViewTextSize(Id.widget_title,COMPLEX_UNIT_SP,if(slim)20f else 22f)
        if(kind!=WidgetKind.ALBUM) {
            square(Id.widget_art,if(slim)64f else 72f)
            setTextViewTextSize(Id.widget_meta,COMPLEX_UNIT_SP,16f)
            padding(Id.widget_root,if(slim)18 else 21,if(slim)2 else 12)
        }
        if(standard) {
            for(id in listOf(Id.widget_remain,Id.widget_position,Id.widget_length))
                setTextViewTextSize(id,COMPLEX_UNIT_SP,16f)
        }
        if(slim)setViewLayoutWidth(Id.widget_controls,185f,COMPLEX_UNIT_DIP)
        else setViewLayoutHeight(Id.widget_controls,72f,COMPLEX_UNIT_DIP)
        square(Id.widget_toggle,if(standard)66f else 56f)
        val inset=if(standard)18 else 15
        padding(Id.widget_toggle,inset,inset)
    }

    private fun RemoteViews.bind(ctx:Context,kind:WidgetKind,s:State) {
        val item=s.item
        fun open(target:String):PendingIntent=commands.getOrPut(OPEN+target) {
            val intent=Intent(OPEN+target).setClassName(ctx,ENTRY)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            PendingIntent.getActivity(ctx,0,intent,FLAGS)
        }
        fun transport(action:String):PendingIntent {
            if(item==null || (s.error && action==TOGGLE))return open("player")
            if(item.video && action==TOGGLE && !s.playing)return open("video")
            return commands.getOrPut(action) {
                val intent=Intent(ctx,PlaybackService::class.java).setAction(action)
                PendingIntent.getForegroundService(ctx,0,intent,FLAGS)
            }
        }
        setOnClickPendingIntent(Id.widget_root,open("player"))
        setTextViewText(Id.widget_title,item?.title ?: "拾光")
        setImageViewResource(Id.widget_art,covers[item?.art ?: 0])
        setImageViewResource(Id.widget_toggle,if(s.playing)D.ic_pause else D.ic_play)
        setContentDescription(Id.widget_toggle,when {
            item==null->"打开媒体库"
            s.playing->"暂停"
            else->"播放"
        })
        setOnClickPendingIntent(Id.widget_previous,transport(PREVIOUS))
        setOnClickPendingIntent(Id.widget_next,transport(NEXT))
        setOnClickPendingIntent(Id.widget_toggle,transport(TOGGLE))
        if(kind!=WidgetKind.ALBUM) {
            val meta=when {
                item==null->"点按选择文件"
                s.error->"点按查看详情"
                else->"${item.ext}  ·  ${speed(s.speed)}"
            }
            setTextViewText(Id.widget_meta,meta)
            setOnClickPendingIntent(Id.widget_meta,open("speed"))
        }
        if(kind==WidgetKind.STANDARD) {
            val active=s.minutes>0
            setViewVisibility(Id.widget_remain,if(active)View.VISIBLE else View.GONE)
            setTextViewText(Id.widget_remain,"剩余 ${s.minutes} 分钟")
            setInt(Id.widget_timer,"setColorFilter",if(active)0xffff926e.toInt() else 0xffcbdeda.toInt())
            setOnClickPendingIntent(Id.widget_remain,open("timer"))
            setOnClickPendingIntent(Id.widget_timer,open("timer"))
            setOnClickPendingIntent(Id.widget_queue,open("queue"))
        }
    }
}
