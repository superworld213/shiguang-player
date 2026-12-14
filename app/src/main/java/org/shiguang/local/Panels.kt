package org.shiguang.local

import android.content.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import kotlinx.coroutines.flow.first
import org.shiguang.local.R.drawable as D

@Composable private fun Line(name:String,icon:Int,on:Boolean=false,action:()->Unit){
    val tint by animateColorAsState(if(on)Hot else Ink,tween(170),label="menu tint")
    Row(Modifier.fillMaxWidth().heightIn(min=55.dp).motionClick(onClick=action),verticalAlignment=Alignment.CenterVertically){
        Glyph(icon,null,tint)
        Label(name,16,tint,false,Modifier.weight(1f).padding(horizontal=15.dp))
        AnimatedVisibility(on,enter=scaleIn()+fadeIn(),exit=scaleOut()+fadeOut()){Glyph(D.ic_check,null,Hot)}
    }
}
@Composable fun Ui.Panel(kind:String,handle:Modifier){
    val title=when(kind) {
        "mode"->"播放顺序"
        "speed"->"播放倍速"
        "timer"->"定时暂停"
        "customTimer"->"自定义时长"
        "widgets"->"桌面小部件"
        "queue"->"播放队列 · ${db.order.size}"
        "manage"->if(isFolder)"管理文件夹" else "管理播放列表"
        "more"->db.byId(focus)?.title?:"文件"
        "pick"->"添加文件"
        "lists"->"添加到播放列表"
        "folders"->"移到文件夹"
        "imported"->"已选中 ${pending.size} 个文件"
        "name"->(if(edit<0)"新建" else "重命名")+(if(folder)"文件夹" else "播放列表")
        "delete"->"确认删除？"
        "license"->"开源许可"
        "source"->"添加音视频"
        else->"拾光 · 1.5"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=21.dp,vertical=12.dp)){
            Column(Modifier.fillMaxWidth().then(handle)){
                Box(Modifier.align(Alignment.CenterHorizontally).size(43.dp,4.dp).clip(CircleShape).background(Color(0xffcfd6d2)))
                Spacer(Modifier.height(9.dp))
                Section(title){Btn(D.ic_x,"关闭"){sheet=""}}
            }
            when(kind){
                "name"->NameForm()
                "queue"->{
                    Line(modes[db.mode],modeIcons[db.mode]){sheet="mode"}
                    val order=db.order
                    val current=db.current
                    val indexInQueue=remember(order,current){order.indexOf(current)}
                    val state=rememberLazyListState(initialFirstVisibleItemIndex=indexInQueue.coerceAtLeast(0))
                    LaunchedEffect(sheet,current) {
                        if(sheet!="queue" || indexInQueue<0)return@LaunchedEffect
                        val layout=snapshotFlow { state.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
                        val space=layout.viewportSize.height-layout.visibleItemsInfo.first().size
                        state.scrollToItem(indexInQueue,-space.coerceAtLeast(0)/2)
                    }
                    LazyColumn(state=state) { itemsIndexed(order,key={_,id->id}){index,id->
                        val highlight=if(id==current)Orange.copy(alpha=.12f) else Color.Transparent
                        val row=Modifier.animateItem().clip(RoundedCornerShape(12.dp)).background(highlight).padding(start=6.dp)
                        db.byId(id)?.let{ i->MediaRow(i,index+1,{p.choose(id);sheet=""},modifier=row){
                            Btn(D.ic_x,"移出队列",Muted,18){p.remove(id);if(db.order.isEmpty()){sheet="";player=false}}
                        }}
                    } }
                }
                "pick"->{
                    Line("从本机导入",D.ic_file_plus){sheet="";picker()}
                    val possible=db.items.filter{it.id !in active?.ids.orEmpty()}
                    LazyColumn(Modifier.weight(1f,false)) {items(possible,key={it.id}){i->
                        MediaRow(i,modifier=Modifier.animateItem(),onClick={picked=if(i.id in picked)picked-i.id else picked+i.id}){
                            MotionCheck(i.id in picked)
                        }
                    }}
                    if(possible.isNotEmpty())Chip("添加所选 (${picked.size})"){if(picked.isNotEmpty())assign(isFolder,group,picked)}
                }
                else->Column(Modifier.verticalScroll(rememberScrollState())) {
                    when(kind){
                        "source"->{
                            Line("浏览本机文件",D.ic_folder){sheet="";browsing=true}
                            Line("使用系统文件选择器",D.ic_file_plus){systemPick()}
                            Label("浏览本机目录需要文件访问权限。仅导入指定文件时，可直接使用系统选择器。",14,Muted,lines=4)
                        }
                        "more"->{
                            Line("添加到播放列表",D.ic_list_plus){pending=listOf(focus);sheet="lists"}
                            Line("移到文件夹",D.ic_folder_input){pending=listOf(focus);sheet="folders"}
                            Line("加入播放队列",D.ic_list_end){p.enqueue(focus);sheet=""}
                            if(grouped && !player && active!=null){
                                val g=active ?: return@Column
                                val ix=g.ids.indexOf(focus)
                                fun change(ids:List<Int>){
                                    val src=(if(isFolder)db.folders else db.lists).toMutableList()
                                    src[group]=g.copy(ids=ids)
                                    if(isFolder)db.folders=src else db.lists=src
                                    db.saveGroups();sheet=""
                                }
                                if(!isFolder){
                                    if(ix>0)Line("上移一位",D.ic_arrow_up){ change(g.ids.toMutableList().apply{add(ix-1,removeAt(ix))}) }
                                    if(ix>=0 && ix<g.ids.lastIndex)Line("下移一位",D.ic_arrow_down){ change(g.ids.toMutableList().apply{add(ix+1,removeAt(ix))}) }
                                }
                                Line(if(isFolder)"从此文件夹移除" else "从此列表移除",D.ic_x){change(g.ids-focus)}
                            }
                        }
                        "manage"->{
                            Line("重命名",D.ic_pencil){newGroup(isFolder,group)}
                            Line("从本机导入",D.ic_file_plus){sheet="";picker()}
                            Line(if(isFolder)"删除文件夹" else "删除播放列表",D.ic_trash){sheet="delete"}
                        }
                        "delete"->{
                            Label("只删除分类，媒体库和手机里的原文件都会保留。",15,Muted,lines=3)
                            Spacer(Modifier.height(18.dp))
                            Chip("确认删除",bg=Hot){
                                if(isFolder){db.folders=db.folders.filterIndexed{i,_->i!=group};navigate("home")}
                                else{db.lists=db.lists.filterIndexed{i,_->i!=group};navigate("lists")}
                                db.saveGroups()
                            }
                        }
                        "imported"->{
                            Label("已放入媒体库，相同文件不会重复导入。",14,Muted)
                            Line("添加到播放列表",D.ic_list_plus){sheet="lists"}
                            Line("移到文件夹",D.ic_folder_input){sheet="folders"}
                            Line("立即播放",D.ic_play){show(pending.first(),pending,0)}
                            Line("完成",D.ic_check){sheet=""}
                        }
                        "folders","lists"->{
                            val f=kind=="folders"
                            Line(if(f)"新建文件夹" else "新建播放列表",D.ic_plus){newGroup(f,ids=pending)}
                            (if(f)db.folders else db.lists).forEachIndexed{idx,g->
                                Line(g.name+" · "+g.ids.size,if(f)D.ic_folder else D.ic_list_music,pending.all{it in g.ids}){assign(f,idx,pending)}
                            }
                        }
                        "mode"->{
                            modes.forEachIndexed{idx,s->Line(s,modeIcons[idx],db.mode==idx){db.reorder(idx);sheet=""}}
                            Label("切换时保持当前位置。倒序从当前项向列表开头播放。",14,Muted,mod=Modifier.padding(vertical=13.dp),lines=3)
                        }
                        "timer"->{
                            val timer=p.timer
                            val active=timer.minutes>0
                            val custom=active && timer.minutes !in timerPresets
                            val left=timer.remainingMs/1000
                            Label(if(active)"剩余 ${left/60} 分 ${left%60} 秒，重新选择可重置定时" else "从现在开始倒计时，到点暂停并保存进度。",
                                14,if(active)Hot else Muted,mod=Modifier.padding(vertical=10.dp),lines=2)
                            timerPresets.forEach { minutes->
                                Line("$minutes 分钟",D.ic_sleep_timer,timer.minutes==minutes){timer.start(minutes);sheet=""}
                            }
                            Line(if(custom)"自定义 · ${timer.minutes} 分钟" else "自定义时长",D.ic_pencil,custom){sheet="customTimer"}
                            if(active)Line("取消定时",D.ic_x){timer.cancel();sheet=""}
                        }
                        "customTimer"->CustomTimer()
                        "speed"->{
                            listOf(.5f,.75f,1f,1.25f,1.5f,1.75f,2f,2.5f).chunked(4).forEach{row->
                                Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    row.forEach{rate->
                                        val on=db.speed==rate
                                        val fill by animateColorAsState(if(on)Color(0xffffe7da) else Paper,tween(145),label="speed selection")
                                        Box(Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(14.dp)).background(fill)
                                            .border(1.dp,if(on)Orange else Color.LightGray,RoundedCornerShape(14.dp)).motionClick(.9f){p.setSpeed(rate);sheet=""},contentAlignment=Alignment.Center){
                                            Label(speed(rate),15,if(on)Hot else Ink,true)
                                        }
                                    }
                                }
                            }
                            Label("切换文件和重新打开时保留当前倍速。",14,Muted,mod=Modifier.padding(vertical=15.dp))
                        }
                        "widgets"->{
                            val context=LocalContext.current
                            val manager=android.appwidget.AppWidgetManager.getInstance(context)
                            Label("也可以长按桌面空白处，在小部件列表中找到「拾光」。",14,Muted,mod=Modifier.padding(vertical=12.dp),lines=3)
                            WidgetKind.entries.forEach { kind->
                                Line(kind.label,D.ic_widgets) {
                                    val sent=runCatching {
                                        manager.isRequestPinAppWidgetSupported &&
                                            manager.requestPinAppWidget(kind.component(context),null,null)
                                    }.getOrDefault(false)
                                    if(!sent)p.message("请从桌面的小部件列表添加拾光")
                                }
                            }
                        }
                        "info"->{
                            Line("桌面小部件",D.ic_widgets){sheet="widgets"}
                            Line("本机文件与权限",D.ic_folder){sheet="";browsing=true}
                            Label("音频在切到后台或熄屏后继续播放，可从系统媒体控制暂停、继续或切换文件。视频退到后台时暂停。",15,Muted,lines=5)
                            Spacer(Modifier.height(12.dp))
                            Label("离线本地影音播放器。音视频由 Android MediaPlayer 播放。WMA 使用 FFmpeg 8.1.4（LGPL 2.1+）解码，通过 AudioTrack 输出。图标采用 Lucide。",15,Muted,lines=8)
                            Line("开源许可",D.ic_info){sheet="license"}
                        }
                        "license"->{
                            val assets=LocalContext.current.assets
                            val text=remember{listOf("lucide.txt","LGPL-2.1.txt").joinToString("\n"){assets.open(it).bufferedReader().use { r->r.readText() }}}
                            Text(text,fontSize=13.sp,lineHeight=18.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
}
@Composable fun Ui.NameForm(){
    val src=if(folder)db.folders else db.lists
    var name by remember {mutableStateOf(src.getOrNull(edit)?.name.orEmpty())}
    Column(Modifier.verticalScroll(rememberScrollState())){
        OutlinedTextField(name,{name=it.take(30)},modifier=Modifier.fillMaxWidth(),placeholder={Text("请输入名称")},singleLine=true,shape=RoundedCornerShape(15.dp))
        if(folder)Label("仅在应用内分类，不会移动或删除手机原文件。",14,Muted,mod=Modifier.padding(vertical=12.dp),lines=3)
        Spacer(Modifier.height(12.dp))
        Chip(if(edit>=0)"保存" else "创建",D.ic_check){
            val n=name.trim()
            if(n.isBlank() || src.withIndex().any{ it.index!=edit && it.value.name==n })p.message("请输入未使用的名称")
            else {
                val gs=src.toMutableList()
                if(edit<0)gs.add(Group(n)) else gs[edit]=gs[edit].copy(name=n)
                if(folder)db.folders=gs else db.lists=gs
                if(pending.isNotEmpty())assign(folder,gs.lastIndex,pending) else db.saveGroups()
                sheet=""
            }
        }
    }
}
