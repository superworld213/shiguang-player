package org.shiguang.local

import android.content.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.*
import org.shiguang.local.R.drawable as D

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.*

@Composable fun Ui.PlayerPage(i:Item,fullscreen:Boolean,handle:Modifier){
    if(fullscreen){
        var controls by remember {mutableStateOf(true)}
        Box(Modifier.fillMaxSize().background(Color.Black).clickable{controls=!controls}){
            Video(Modifier.fillMaxSize())
            AnimatedVisibility(controls,enter=fadeIn(tween(245))+slideInVertically(tween(295,easing=glide)){-it/2},exit=fadeOut(tween(170))+slideOutVertically(tween(180)){-it/2}){
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(.5f)).padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically){
                    Btn(D.ic_arrow_left,"退出全屏",White){full=false}
                    Label(i.title,16,White,true,Modifier.weight(1f))
                    Chip(speed(db.speed)){sheet="speed"}
                }
            }
            AnimatedVisibility(controls,modifier=Modifier.align(Alignment.BottomCenter),enter=fadeIn(tween(245))+slideInVertically(tween(295,easing=glide)){it/2},exit=fadeOut(tween(170))+slideOutVertically(tween(180)){it/2}){
                Column(Modifier.fillMaxWidth().background(Color.Black.copy(.55f)).padding(horizontal=40.dp,vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Progress(i);Controls(true)
                }
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff365355),Color(0xff132b2e),Color(0xff0d2024))))){
        val imageSize=minOf(324.dp,maxWidth-76.dp,(maxHeight*.405f).coerceAtLeast(165.dp))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=maxHeight).padding(bottom=15.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceBetween){
            Row(Modifier.fillMaxWidth().height(57.dp).then(handle).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                Btn(D.ic_chevron_down,"收起",White,25){player=false}
                MovingText(if(i.video)"视频播放" else "音频播放",15,White,true)
                Btn(D.ic_ellipsis,"更多",White,26){focus=i.id;sheet="more"}
            }
            if(i.video){
                Box(Modifier.fillMaxWidth().aspectRatio(16f/9f).background(Color.Black)){
                    Video(Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomEnd).padding(9.dp)){
                        Btn(D.ic_maximize,"全屏",White,21,Color.Black.copy(.45f)){full=true}
                    }
                }
            } else Album(i,imageSize)
            Row(Modifier.fillMaxWidth().padding(horizontal=26.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    MovingText(i.title,25,White,true)
                    MovingText(if(p.loading)"正在准备…" else (db.folders.find{i.id in it.ids}?.name?:"本地文件")+"  ·  "+i.ext,14,Mist)
                }
                Btn(D.ic_list_plus,"添加到播放列表",White,27){pending=listOf(i.id);sheet="lists"}
            }
            Box(Modifier.padding(horizontal=26.dp,vertical=6.dp)){Progress(i)}
            Controls()
            Row(Modifier.fillMaxWidth().padding(horizontal=23.dp,vertical=12.dp).clip(RoundedCornerShape(20.dp)).background(White.copy(.065f)).padding(vertical=13.dp)){
                listOf("mode","speed","timer","queue").forEach { s->
                    Column(Modifier.weight(1f).motionClick(.93f){sheet=s},horizontalAlignment=Alignment.CenterHorizontally){
                        val timerOn=s=="timer" && p.timer.minutes>0
                        val tint by animateColorAsState(if(timerOn)Orange else White,tween(180),label="timer tint")
                        when(s){
                            "mode"->MotionIcon(modeIcons[db.mode],null,White,24)
                            "speed"->MovingText(speed(db.speed),17,White,true)
                            "timer"->MotionIcon(D.ic_sleep_timer,"定时暂停",tint,24)
                            else->MotionIcon(D.ic_list_music,null,White,24)
                        }
                        Spacer(Modifier.height(5.dp))
                        when(s){
                            "mode"->MovingText(modes[db.mode],13,Mist)
                            "speed"->MovingText("播放倍速",13,Mist)
                            "timer"->TimerLabel(p.timer)
                            else->MovingText("队列 (${db.order.size})",13,Mist)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun TimerLabel(timer:SleepTimer) {
    val remaining=timer.remainingMs
    if(remaining>0)Label(timerClock(remaining),13,Orange,true)
    else Label("定时",13,Mist)
}
@Composable fun Ui.Video(mod:Modifier){
    BoxWithConstraints(mod,contentAlignment=Alignment.Center){
        val w=minOf(maxWidth,maxHeight*p.aspect)
        AndroidView(factory={ctx->SurfaceView(ctx).apply {
            holder.addCallback(object:SurfaceHolder.Callback{
                override fun surfaceCreated(h:SurfaceHolder){p.display(h)}
                override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int) = Unit
                override fun surfaceDestroyed(h:SurfaceHolder){p.detach(h)}
            })
        }},modifier=Modifier.size(w,w/p.aspect))
    }
}
@Composable fun Ui.Controls(compact:Boolean=false) {
    Row(Modifier.widthIn(max=435.dp).fillMaxWidth().padding(horizontal=19.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        Btn(D.ic_skip_back,"上一项",White,24){p.change(-1)}
        Jump(false)
        Btn(if(p.playing)D.ic_pause else D.ic_play,if(p.playing)"暂停" else "播放",White,29,Orange,if(compact)54 else 70){p.toggle()}
        Jump(true)
        Btn(D.ic_skip_forward,"下一项",White,24){p.change(1)}
    }
}
@Composable fun Ui.Jump(forward:Boolean){
    val turn=remember{Animatable(0f)}
    val scope=rememberCoroutineScope()
    Box(Modifier.size(44.dp).motionClick(.88f){
        p.seek(p.position+if(forward)10000 else -10000)
        scope.launch {
            turn.snapTo(if(forward)-62f else 62f)
            turn.animateTo(0f,spring(.63f,380f))
        }
    },contentAlignment=Alignment.Center){
        Box(Modifier.graphicsLayer { rotationZ=turn.value }) {
            Glyph(if(forward)D.ic_rotate_cw else D.ic_rotate_ccw,if(forward)"快进十秒" else "后退十秒",White,28)
        }
        Label("10",10,White,true)
    }
}
@Composable fun Ui.Progress(i:Item){
    var preview by remember(i.id){mutableStateOf<Long?>(null)}
    val ms=preview?:p.position
    val target=(ms.toFloat()/i.length.coerceAtLeast(1)).coerceIn(0f,1f)
    val smooth=remember(i.id){Animatable(target)}
    val dragging=preview!=null
    LaunchedEffect(target,dragging) {
        if(dragging)smooth.snapTo(target)
        else smooth.animateTo(target,tween(240,easing=if(abs(target-smooth.value)>.045f)glide else LinearEasing))
    }
    val emphasis by animateFloatAsState(if(dragging)1.4f else 1f,spring(.75f,510f),label="scrub emphasis")
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(if(i.video)36.dp else 55.dp)
            .pointerInput(i.id,i.length){detectTapGestures { if(i.length>0)p.seek((i.length*it.x/size.width).toLong()) }}
            .pointerInput(i.id,i.length){detectHorizontalDragGestures(
                onDragEnd={preview?.let{p.seek(it)};preview=null},onDragCancel={preview=null}
            ){event,_->if(i.length>0)preview=(i.length*(event.position.x/size.width).coerceIn(0f,1f)).toLong()}}){
            val ratio=if(dragging)target else smooth.value
            val y=size.height/2
            if(i.video){
                drawLine(White.copy(.22f),Offset(0f,y),Offset(size.width,y),5.dp.toPx(),StrokeCap.Round)
                drawLine(Orange,Offset(0f,y),Offset(size.width*ratio,y),5.dp.toPx(),StrokeCap.Round)
                drawCircle(Orange,7.dp.toPx()*emphasis,Offset(size.width*ratio,y))
            }else repeat(68){n->
                val distance=abs(n-68*ratio)
                val pulse=(1f-distance/3.8f).coerceIn(0f,1f)*(if(p.playing || dragging)emphasis else 0f)
                val h=((4+abs(sin(n*.241)*cos(n*2.14)*33)+12*abs(sin(n*1.73))).dp.toPx()/2+6.dp.toPx()*pulse).coerceAtMost(y-2.dp.toPx())
                val x=(n+.5f)*size.width/68
                val tint=androidx.compose.ui.graphics.lerp(Color(0xff516969),Color(0xffff794c),(68*ratio-n).coerceIn(0f,1f))
                drawLine(tint,Offset(x,y-h),Offset(x,y+h),3.dp.toPx(),StrokeCap.Round)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            Label(clock(ms),13,Mist);Label(clock(i.length),13,Mist)
        }
    }
}
@Composable private fun Ui.Album(i:Item,side:Dp){
    val scale by animateFloatAsState(if(p.playing)1f else .93f,
        spring(.78f,225f),label="album playback")
    val queue=db.order
    Box(Modifier.size(side).graphicsLayer {scaleX=scale;scaleY=scale}
        .clip(RoundedCornerShape(23.dp)).background(Ink)){
        AnimatedContent(i,contentKey={it.id},transitionSpec={
            val sign=if(queue.indexOf(targetState.id)>=queue.indexOf(initialState.id))1 else -1
            (slideInHorizontally(tween(455,easing=glide)){sign*it}+fadeIn(tween(245),initialAlpha=.7f)) togetherWith
                (slideOutHorizontally(tween(455,easing=glide)){-sign*it}+fadeOut(tween(400),targetAlpha=.72f))
        },label="track cover") { row -> Art(row,Modifier.fillMaxSize()) }
    }
}

@Composable fun PlayingBars(tint:Color,side:Int){
    val cycle=rememberInfiniteTransition(label="playing")
    val phase by cycle.animateFloat(0f,2f*PI.toFloat(),
        infiniteRepeatable(tween(1600,easing=LinearEasing)),label="level")
    Canvas(Modifier.size(side.dp)){
        repeat(4){index->
            val x=(index+.5f)*size.width/4f
            val h=size.height*(.15f+.27f*abs(sin(phase*(if(index%2==0)1f else 2f)+index*1.2f)))
            drawLine(tint,Offset(x,center.y-h),Offset(x,center.y+h),size.width*.13f,StrokeCap.Round)
        }
    }
}
