package org.shiguang.local

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.launch
import org.shiguang.local.R.drawable as D

private val tabs=listOf("home","lists","history")
internal val glide=CubicBezierEasing(.23f,.52f,.24f,1f)
internal const val PAGE_MS=350
internal const val PANEL_MS=370

/** Keep the hit target stable while the drawing compresses under the finger. */
fun Modifier.motionClick(pressedScale:Float=.97f,onClick:()->Unit):Modifier = composed {
    val source=remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(down)pressedScale else 1f,
        if(down)tween(85,easing=LinearOutSlowInEasing) else spring(.65f,560f),label="press")
    val impulse=remember{Animatable(1f)}
    val scope=rememberCoroutineScope()
    this.graphicsLayer { scaleX=minOf(scale,impulse.value);scaleY=scaleX }
        .clickable(interactionSource=source,indication=LocalIndication.current){
            // Very short taps can arrive between frames. Give those a release too.
            if(scale>pressedScale+.005f)scope.launch {
                impulse.snapTo(pressedScale)
                impulse.animateTo(1f,spring(.7f,620f))
            }
            onClick()
        }
}

internal fun Modifier.ignoreTouches(ignore:Boolean):Modifier = if(!ignore)this else
    pointerInput(Unit){awaitPointerEventScope{
        while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}
    }}

@Composable fun MotionCheck(on:Boolean) {
    val bg by animateColorAsState(if(on)Orange else Paper,tween(180),label="check fill")
    val edge by animateColorAsState(if(on)Orange else Muted,tween(180),label="check border")
    Box(Modifier.size(24.dp).clip(CircleShape).background(bg).border(1.dp,edge,CircleShape),contentAlignment=Alignment.Center){
        AnimatedVisibility(on,enter=scaleIn(spring(.55f,470f),.28f)+fadeIn(tween(120)),
            exit=scaleOut(tween(140),.4f)+fadeOut(tween(100))){
            Glyph(D.ic_check,null,White,17)
        }
    }
}

@Composable fun MotionIcon(res:Int,desc:String?,tint:Color,size:Int) {
    AnimatedContent(res,transitionSpec={
        (scaleIn(tween(260,easing=glide),.55f)+fadeIn(tween(150))) togetherWith
            (scaleOut(tween(150),.55f)+fadeOut(tween(110)))
    },contentAlignment=Alignment.Center,label="icon"){
        Glyph(it,desc,tint,size)
    }
}

@Composable fun MovingText(text:String,sp:Int=15,color:Color=Ink,bold:Boolean=false) {
    AnimatedContent(text,transitionSpec={
        (slideInVertically(tween(285,easing=glide)){it/2}+fadeIn(tween(200,55))) togetherWith
            (slideOutVertically(tween(180)){-it/2}+fadeOut(tween(130)))
    },label="value"){Label(it,sp,color,bold)}
}

@Composable fun Ui.Navigation(host:MainActivity) {
    val route=if(browsing)"browser" else page
    val root=route in tabs
    val expanded=player && db.item!=null
    val fullscreen=expanded && db.item?.video==true && full
    val shade by animateFloatAsState(if(expanded).22f else 0f,tween(325),label="depth")
    val shrink by animateFloatAsState(if(expanded).955f else 1f,tween(390,easing=glide),label="library depth")
    Box(Modifier.fillMaxSize().background(Paper)){
        Column(Modifier.fillMaxSize().ignoreTouches(expanded).graphicsLayer{scaleX=shrink;scaleY=shrink}){
            AnimatedContent(route,Modifier.weight(1f).fillMaxWidth(),transitionSpec={
                val bothTabs=initialState in tabs && targetState in tabs
                val forward=if(bothTabs)tabs.indexOf(targetState)>tabs.indexOf(initialState)
                    else targetState=="browser" || (initialState!="browser" && targetState !in tabs)
                val sign=if(forward)1 else -1
                val distance=if(bothTabs)6 else 3
                (slideInHorizontally(tween(PAGE_MS,easing=glide)){sign*it/distance}+
                    fadeIn(tween(245,45))) togetherWith
                    (slideOutHorizontally(tween(260,easing=FastOutSlowInEasing)){-sign*it/8}+fadeOut(tween(175)))
            },label="library navigation"){ screen->
                Box(Modifier.fillMaxSize().ignoreTouches(screen!=route || expanded)){
                    if(screen=="browser") FileBrowser(host) else LibraryPage(screen)
                }
            }
            AnimatedVisibility(root,enter=expandVertically(tween(280,easing=glide))+fadeIn(),
                exit=shrinkVertically(tween(220))+fadeOut()){ BottomTabs() }
        }
        Box(Modifier.fillMaxSize().drawBehind{if(shade>0f)drawRect(Ink.copy(alpha=shade))})
        AnimatedVisibility(expanded,
            enter=slideInVertically(tween(460,easing=CubicBezierEasing(.29f,.32f,.18f,1f))){it}+fadeIn(tween(185)),
            exit=slideOutVertically(tween(320,easing=FastOutSlowInEasing)){it}+fadeOut(tween(190,105))) {
            val file=db.item
            val pull=rememberPull(expanded && !fullscreen){player=false}
            if(file!=null)Box(Modifier.fillMaxSize().ignoreTouches(!expanded).then(pull.offset)){
                PlayerPage(file,fullscreen,pull.handle)
            }
        }
    }
}

@Composable private fun Ui.BottomTabs(){
    val idx=tabs.indexOf(page).coerceAtLeast(0)
    val indicator by animateFloatAsState(idx.toFloat(),spring(.82f,380f),label="tab position")
    Column{
        HorizontalDivider(color=Color(0xffe5ebe7))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=7.dp)){
            val slot=maxWidth/3
            Box(Modifier.offset(x=(slot-60.dp)/2).graphicsLayer{translationX=slot.toPx()*indicator}
                .size(60.dp,32.dp).clip(CircleShape).background(Color(0xffffe5d7)))
            Row(Modifier.fillMaxWidth()){
                tabs.forEachIndexed { n,tab->
                    val active=idx==n
                    val color by animateColorAsState(if(active)Hot else Muted,tween(235),label="tab color")
                    val scale by animateFloatAsState(if(active)1.08f else .96f,spring(.62f,430f),label="tab icon")
                    Column(Modifier.weight(1f).motionClick(.94f){navigate(tab)},horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.size(60.dp,32.dp).graphicsLayer{scaleX=scale;scaleY=scale},contentAlignment=Alignment.Center){
                            Glyph(listOf(D.ic_library,D.ic_list_music,D.ic_rotate_ccw_clock)[n],null,color)
                        }
                        Label(listOf("媒体库","播放列表","播放历史")[n],12,color,active)
                    }
                }
            }
        }
    }
}

/** The outgoing panel keeps its original kind until the exit transition finishes. */
@Composable fun Ui.SheetLayer() {
    val current=sheet
    var last by remember{mutableStateOf("")}
    if(current.isNotEmpty())SideEffect{last=current}
    val kind=current.ifEmpty{last}
    AnimatedVisibility(current.isNotEmpty(),enter=fadeIn(tween(235)),exit=fadeOut(tween(260))){
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(.48f))
            .clickable(interactionSource=null,indication=null){sheet=""},contentAlignment=Alignment.BottomCenter) {
            val limit=maxHeight*.92f
            val pull=rememberPull(current.isNotEmpty()){sheet=""}
            val motion=Modifier.animateEnterExit(
                enter=slideInVertically(tween(PANEL_MS,easing=glide)){it},
                exit=slideOutVertically(tween(250,easing=FastOutSlowInEasing)){it})
            Box(motion.then(pull.offset).widthIn(max=600.dp).fillMaxWidth().heightIn(max=limit)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart=28.dp,topEnd=28.dp))
                .background(Paper).clickable(interactionSource=null,indication=null){}){
                AnimatedContent(kind,transitionSpec={
                    ((fadeIn(tween(175,85))+slideInHorizontally(tween(300,easing=glide)){it/5}) togetherWith
                        (fadeOut(tween(125))+slideOutHorizontally(tween(210)){-it/7})).using(
                            SizeTransform { _,_->tween(315,easing=glide) })
                },contentAlignment=Alignment.BottomCenter,label="panel navigation"){visibleKind->
                    Box(Modifier.ignoreTouches(visibleKind!=current)){ Panel(visibleKind,pull.handle) }
                }
            }
        }
    }
}
class PullMotion(val offset:Modifier,val handle:Modifier)

@Composable fun rememberPull(enabled:Boolean,dismiss:()->Unit):PullMotion {
    var amount by remember{mutableFloatStateOf(0f)}
    var dragging by remember{mutableStateOf(false)}
    val threshold=with(LocalDensity.current){68.dp.toPx()}
    val settle by animateFloatAsState(amount,if(dragging)snap() else spring(.79f,470f),label="drag settle")
    val latest by rememberUpdatedState(dismiss)
    LaunchedEffect(enabled){ if(enabled){amount=0f;dragging=false} }
    val handle=if(!enabled) Modifier else Modifier.pointerInput(threshold) {
        detectVerticalDragGestures(
            onDragStart={dragging=true},
            onDragCancel={amount=0f;dragging=false},
            onDragEnd={
                if(amount>=threshold) latest() else amount=0f
                dragging=false
            }
        ){change,dy->
            change.consume()
            amount=(amount+dy).coerceIn(0f,threshold*5f)
        }
    }
    return PullMotion(Modifier.graphicsLayer{translationY=if(dragging)amount else settle},handle)
}

