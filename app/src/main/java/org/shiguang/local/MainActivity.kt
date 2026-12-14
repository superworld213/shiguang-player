package org.shiguang.local

import android.content.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import android.graphics.BitmapFactory
import android.content.pm.ActivityInfo
import android.net.Uri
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

class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<PlaybackService?>(null)
    private var widgetIntent by mutableStateOf<Intent?>(null)
    private var started=false
    private val connection=object:ServiceConnection{
        override fun onServiceConnected(name:ComponentName,binder:android.os.IBinder) {
            service=(binder as PlaybackService.Local).owner.also { it.visible=started }
        }
        override fun onServiceDisconnected(name:ComponentName) { service=null }
    }
    override fun onCreate(savedInstanceState:android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null)receiveWidget(intent)
        enableEdgeToEdge()
        bindService(Intent(this,PlaybackService::class.java),connection,BIND_AUTO_CREATE)
        setContent { MaterialTheme(colorScheme=lightColorScheme(primary=Teal, onSurface=Ink,surface=Paper)) {
            service?.let { owner ->
                val ui=remember(owner) { Ui(owner.player) }
                LaunchedEffect(widgetIntent) {
                    val target=widgetIntent?.action?.removePrefix(PlayerWidgets.OPEN) ?: return@LaunchedEffect
                    widgetIntent=null
                    ui.browsing=false
                    ui.full=false
                    ui.player=ui.db.item!=null
                    ui.sheet=if(ui.player && target in listOf("speed","timer","queue"))target else ""
                    if(!ui.player)ui.navigate("home")
                    if(target=="video" && ui.db.item?.video==true && !owner.player.playing)owner.player.toggle()
                }
                ui.App(this)
            }
        } }
    }
    private fun receiveWidget(incoming:Intent) {
        if(incoming.component?.className==PlayerWidgets.ENTRY &&
            incoming.action?.startsWith(PlayerWidgets.OPEN)==true)widgetIntent=incoming
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        receiveWidget(intent)
    }
    override fun onStart(){
        super.onStart()
        started=true
        service?.let { it.visible=true;it.timer.refresh() }
    }
    override fun onStop() {
        started=false
        service?.let{
            it.visible=false
            if(it.player.lib.item?.video==true)it.player.pause() else it.player.checkpoint()
        }
        super.onStop()
    }
    override fun onDestroy() { unbindService(connection);super.onDestroy() }
}
val Paper=Color(0xfffcfcf9)
val Ink=Color(0xff17282a)
val Teal=Color(0xff193638)
val Orange=Color(0xfffa6035)
val Hot=Color(0xffd84a20)
val Muted=Color(0xff617172)
val Mist=Color(0xffbed0ce)
val White=Color.White
val covers=listOf(D.cover0,D.cover1,D.cover2,D.cover3,D.cover4,D.cover5)
val modes=listOf("顺序播放","随机播放","倒序播放")
val modeIcons=listOf(D.ic_arrow_down_wide_narrow,D.ic_shuffle,D.ic_arrow_up_narrow_wide)
fun speed(v:Float)=v.toString()+"×"

@Composable fun Label(s:String,sp:Int=15,c:Color=Ink,bold:Boolean=false,mod:Modifier=Modifier,lines:Int=1) {
    Text(s,mod,color=c,fontSize=sp.sp,lineHeight=(sp*1.42).sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal,maxLines=lines,overflow=TextOverflow.Ellipsis)
}
@Composable fun Glyph(res:Int,desc:String?,tint:Color=Ink,size:Int=22) {
    Icon(painterResource(res),desc,Modifier.size(size.dp),tint)
}
@Composable fun Btn(res:Int,desc:String,tint:Color=Ink,size:Int=23,bg:Color=Color.Transparent,diam:Int=44,action:()->Unit){
    Box(Modifier.size(diam.dp).motionClick(.86f,onClick=action).clip(CircleShape).background(bg),contentAlignment=Alignment.Center){
        if(res==D.ic_play || res==D.ic_pause)MotionIcon(res,desc,tint,size) else Glyph(res,desc,tint,size)
    }
}
@Composable fun Chip(s:String,res:Int?=null,bg:Color=Teal,c:Color=White,action:()->Unit) {
    Row(Modifier.motionClick(.94f,onClick=action).clip(CircleShape).background(bg).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        if(res!=null)Glyph(res,null,c,18)
        MovingText(s,14,c,true)
    }
}
@Composable fun Link(s:String,res:Int,c:Color=Muted,action:()->Unit){
    Row(Modifier.heightIn(min=44.dp).motionClick(onClick=action),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
        Glyph(res,null,c,17);Label(s,13,c)
    }
}
// Six bundled illustrations. A single unscaled bitmap per cover avoids decoding
// a density-upscaled copy for every thumbnail during a screen transition.
private val artCache=android.util.LruCache<Int,ImageBitmap>(6)
@Composable fun artPainter(index:Int):BitmapPainter{
    val resources=LocalContext.current.resources
    return remember(index) {
        val image=artCache[index] ?: BitmapFactory.decodeResource(resources,covers[index],
            BitmapFactory.Options().apply{inScaled=false}).asImageBitmap().also {
                it.prepareToDraw()
                artCache.put(index,it)
            }
        BitmapPainter(image)
    }
}
@Composable fun Art(i:Item?,mod:Modifier){
    Image(artPainter(i?.art?:0),null,mod,contentScale=ContentScale.Crop)
}
class Ui(val p:Playback) {
    val db=p.lib
    var page by mutableStateOf("home")
    var group by mutableIntStateOf(0)
    var sheet by mutableStateOf("")
    var player by mutableStateOf(false)
    var full by mutableStateOf(false)
    var query by mutableStateOf("")
    var focus by mutableIntStateOf(0)
    var folder by mutableStateOf(false)
    var edit by mutableIntStateOf(-1)
    var pending by mutableStateOf<List<Int>>(emptyList())
    var picked by mutableStateOf<List<Int>>(emptyList())
    var importing by mutableStateOf(false)
    lateinit var picker:()->Unit
    lateinit var systemPick:()->Unit
    lateinit var importFiles:(List<Uri>)->Unit
    var browsing by mutableStateOf(false)
    val grouped get()=page=="list" || page=="folder"
    val isFolder get()=page=="folder"
    val active get()=(if(isFolder)db.folders else db.lists).getOrNull(group)
    fun navigate(target:String){page=target;sheet="";query=""}
    fun back(){
        when {
            sheet=="customTimer"->sheet="timer"
            sheet.isNotEmpty()-> sheet=""
            full->full=false
            player->player=false
            page=="list"->navigate("lists")
            else->navigate("home")
        }
    }
    fun show(id:Int,ids:List<Int>,mode:Int=db.mode){p.choose(id,ids,mode);player=true;sheet=""}
    fun newGroup(isF:Boolean,index:Int=-1,ids:List<Int> = emptyList()) {
        folder=isF;edit=index;pending=ids;sheet="name"
    }
    fun assign(isF:Boolean,idx:Int,ids:List<Int>){
        db.assign(isF,idx,ids)
        p.message(if(isF)"已移入文件夹" else "已添加到播放列表")
        sheet=""
    }
}

@Composable fun Ui.App(host:MainActivity){
    val scope=rememberCoroutineScope()
    importFiles={uris->
        if(!importing && uris.isNotEmpty())scope.launch {
            importing=true
            try {
                val rows=withContext(Dispatchers.IO){uris.mapNotNull{ensureActive();runCatching{inspect(host,it)}.getOrNull()}}
                val ids=db.add(rows)
                if(ids.isNotEmpty()){
                    browsing=false
                    if(grouped) assign(isFolder,group,ids)
                    else {pending=ids;sheet="imported"}
                }
                if(rows.size!=uris.size)p.message("已跳过 ${uris.size-rows.size} 个无法读取或不支持的文件")
            } finally { importing=false }
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result->
        val intent=result.data
        if(result.resultCode==android.app.Activity.RESULT_OK && intent!=null){
            val uris=buildList {
                intent.data?.let {add(it)}
                intent.clipData?.let{clip->for(i in 0 until clip.itemCount)clip.getItemAt(i).uri?.let{ add(it) }}
            }.distinct()
            importFiles(uris)
        }
    }
    picker={sheet="source"}
    systemPick={
        sheet=""
        if(!importing)importer.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true)
            putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        })
    }
    val dark=player && db.item!=null
    val fullscreen=dark && db.item?.video==true && full
    LaunchedEffect(fullscreen,dark,p.playing,db.item?.video) {
        val win=host.window
        val ctrl=WindowCompat.getInsetsController(win,win.decorView)
        ctrl.isAppearanceLightStatusBars=!dark
        ctrl.isAppearanceLightNavigationBars=!dark
        if(fullscreen){
            ctrl.systemBarsBehavior=androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            host.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ctrl.show(WindowInsetsCompat.Type.systemBars())
            host.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            if(full) full=false
        }
        if(dark && db.item?.video==true && p.playing)win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    BackHandler(sheet!="" || player || page!="home"){back()}
    Box(Modifier.fillMaxSize().background(if(dark)Teal else Paper).then(if(fullscreen)Modifier else Modifier.systemBarsPadding()).imePadding()){
        Navigation(host)
        SheetLayer()
        AnimatedVisibility(importing,enter=fadeIn(tween(170)),exit=fadeOut(tween(150))){ Box(Modifier.fillMaxSize().background(Ink.copy(alpha=.38f)).motionClick{},contentAlignment=Alignment.Center){
            Row(Modifier.clip(RoundedCornerShape(18.dp)).background(Paper).padding(24.dp),verticalAlignment=Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp));Label("   正在读取媒体文件")
            }
        }
        }
        if(p.error.isNotEmpty()){
            val missing=db.item?.uri?.startsWith("file:")==true && !canBrowse(host)
            AlertDialog(onDismissRequest={p.error=""},title={Text("无法播放")},text={Text(p.error)},
                confirmButton={TextButton(onClick={
                    p.error=""
                    player=false
                    sheet=""
                    if(missing)browsing=true else picker()
                }){Text(if(missing)"管理文件权限" else "重新导入")}},
                dismissButton={TextButton(onClick={p.error=""}){Text("关闭")}})
        }
    }
}

@Composable fun Ui.LibraryPage(page:String){
    val grouped=page=="folder" || page=="list"
    val isFolder=page=="folder"
    val active=if(grouped)(if(isFolder)db.folders else db.lists).getOrNull(group) else null
    val root=page in listOf("home","history","lists")
    val title=when(page){"search"->"搜索媒体库";"all"->"全部文件";"history"->"播放历史";"lists"->"播放列表";"folder","list"->active?.name.orEmpty();else->"媒体库"}
    val ids=when(page){
        "history"->db.history
        "folder","list"->active?.ids.orEmpty()
        "search"->db.items.filter{it.name.contains(query,true)}.map{it.id}
        else->db.items.map{it.id}
    }
    Column(Modifier.fillMaxSize()){
        Row(Modifier.fillMaxWidth().height(70.dp).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
            if(!root)Btn(D.ic_arrow_left,"返回"){back()}
            Label(title,if(root)29 else 20,Ink,true,Modifier.weight(1f).padding(start=4.dp))
            if(page=="home"){
                Btn(D.ic_folder,"浏览本机文件",Teal){browsing=true}
                Btn(D.ic_search,"搜索"){navigate("search")}
            }
            if(page=="history"){
                Btn(D.ic_widgets,"桌面小部件"){sheet="widgets"}
                Btn(D.ic_info,"关于拾光"){sheet="info"}
            }
            if(grouped)Btn(D.ic_ellipsis,"管理"){sheet="manage"}
            else if(page!="history" && page!="search") {
                Spacer(Modifier.width(8.dp))
                Btn(D.ic_plus,if(page=="lists")"新建播放列表" else "导入本地文件",White,24,Orange,42){if(page=="lists")newGroup(false) else picker()}
            }
        }
        if(page=="search")OutlinedTextField(query,{query=it},placeholder={Text("输入文件名或扩展名")},singleLine=true,modifier=Modifier.fillMaxWidth().padding(horizontal=20.dp),shape=RoundedCornerShape(16.dp))
        key(page,group){
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(start=20.dp,end=20.dp,bottom=12.dp)){
                if(page=="home"){
                    item { Hero()
                        Section("我的文件夹"){Link("新建",D.ic_folder_plus){newGroup(true)}}
                        if(db.folders.isEmpty())EmptyAction("新建文件夹，分类整理音频和视频",D.ic_folder_plus){newGroup(true)}
                        else Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            db.folders.forEachIndexed { index,g->
                                val even=index%2==0
                                Column(Modifier.width(167.dp).motionClick(.94f){group=index;navigate("folder")}.clip(RoundedCornerShape(19.dp)).background(if(even) Color(0xfff5eae0) else Color(0xffe1eee8))
                                    .padding(16.dp)){
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                        Glyph(D.ic_folder,null,if(even)Color(0xffee9e54) else Color(0xff56a99b),34)
                                        Glyph(D.ic_arrow_up_right,null,Muted,17)
                                    }
                                    Spacer(Modifier.height(10.dp));Label(g.name,16,Ink,true);Label("${g.ids.size} 个文件",13,Muted)
                                }
                            }
                        }
                        Section("最近添加"){Link("全部 ${db.items.size}",D.ic_chevron_right){navigate("all")}}
                    }
                }
                if(grouped) item {
                    val videos=ids.count{db.byId(it)?.video==true}
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xffe4efe9)).padding(16.dp),verticalAlignment=Alignment.CenterVertically){
                        Glyph(if(isFolder)D.ic_folder else D.ic_list_music,null,Color(0xff40887d),36)
                        Column(Modifier.weight(1f).padding(start=14.dp)){Label("${ids.size} 个文件",16,Ink,true);Label("音频 ${ids.size-videos}  ·  视频 $videos",12,Muted)}
                        Chip("添加",D.ic_plus){picked=emptyList();sheet="pick"}
                    }
                    if(ids.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween){
                        Link("播放全部",D.ic_circle_play,Teal){show(ids.first(),ids,0)}
                        Link("倒序播放",modeIcons[2]){show(ids.last(),ids,2)}
                        Link("随机播放",D.ic_shuffle){show(ids.random(),ids,1)}
                    }
                }
                if(page=="lists"){
                    if(db.lists.isEmpty())item{EmptyAction("新建播放列表",D.ic_list_plus){newGroup(false)}}
                    itemsIndexed(db.lists,key={_,g->g.name}){i,g->
                        Row(Modifier.animateItem().fillMaxWidth().height(82.dp).motionClick{group=i;navigate("list")},verticalAlignment=Alignment.CenterVertically){
                            Art(g.ids.firstOrNull()?.let(db::byId),Modifier.size(56.dp).clip(RoundedCornerShape(13.dp)))
                            Column(Modifier.weight(1f).padding(start=15.dp)){Label(g.name,17,Ink,true);Label("${g.ids.size} 个文件",13,Muted)}
                            Glyph(D.ic_chevron_right,null,Muted)
                        }
                    }
                }else{
                    if(ids.isEmpty())item{
                        if(page=="history" || page=="search")Label(if(page=="history")"还没有播放记录" else "没有匹配的文件",14,Muted,mod=Modifier.padding(vertical=24.dp))
                        else EmptyAction(if(grouped)"从媒体库添加文件" else "选择本地文件",D.ic_file_plus){
                            if(grouped){picked=emptyList();sheet="pick"}else picker()
                        }
                    }
                    itemsIndexed(if(page=="home")ids.take(6) else ids,key={_,id->id}){idx,id->
                        db.byId(id)?.let { i->MediaRow(i,if(page=="list")idx+1 else 0,onClick={show(id,ids)},modifier=Modifier.animateItem()) {
                            Btn(D.ic_ellipsis_vertical,"更多 "+i.title,Muted,20){focus=id;sheet="more"}
                        } }
                    }
                }
            }
        }
        if(page!="home")db.item?.let { Mini(it) }
    }
}
@Composable fun Section(title:String,action:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().height(59.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        Label(title,19,Ink,true);action()
    }
}
@Composable fun EmptyAction(s:String,res:Int,action:()->Unit){
    Row(Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xffecf1ec)).motionClick(onClick=action),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)){
        Glyph(res,null,Teal);Label(s,14,Teal)
    }
}
@Composable fun Ui.Hero() {
    val i=db.item
    Box(Modifier.fillMaxWidth().height(181.dp).motionClick{if(i!=null)player=true else picker()}.clip(RoundedCornerShape(23.dp))){
        Crossfade(i?.art,animationSpec=tween(390),label="hero artwork"){art->
            Image(artPainter(art?:0),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xdd081f24),Color(0x10081f24)))).background(Brush.verticalGradient(listOf(Color.Transparent,Color(0x80081f24)))))
        Column(Modifier.fillMaxSize().padding(20.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){if(!player && p.playing)PlayingBars(White,18) else Glyph(D.ic_audio_lines,null,White,18);Label("  "+if(i==null)"拾光  ·  本地影音" else if(p.playing)"正在播放" else "继续播放",13,White,true)}
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    MovingText(i?.title ?: "添加本地文件",25,White,true)
                    Label(if(i==null)"支持 WMA、MP3、MP4 等格式" else (if(i.video)"视频" else "音频")+"  ·  "+clock(p.position)+" / "+clock(i.length),13,White)
                }
                Btn(if(i==null)D.ic_plus else if(p.playing)D.ic_pause else D.ic_play,"主操作",Teal,23,White,48){if(i==null)picker() else p.toggle()}
            }
            Spacer(Modifier.height(17.dp))
            if(i!=null)Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(White.copy(alpha=.35f))){
                val ratio by animateFloatAsState((p.position.toFloat()/i.length.coerceAtLeast(1)).coerceIn(0f,1f),tween(250,easing=LinearEasing),label="hero progress")
                Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(Orange))
            }
        }
    }
}
@Composable fun Ui.Mini(i:Item){
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=6.dp).clip(RoundedCornerShape(16.dp)).background(Teal).motionClick{player=true}.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
        Crossfade(i,animationSpec=tween(280),label="mini artwork"){ Art(it,Modifier.size(44.dp).clip(RoundedCornerShape(9.dp))) }
        Column(Modifier.weight(1f).padding(start=10.dp)){MovingText(i.title,14,White,true);Label(clock(p.position)+" / "+clock(i.length),12,Mist)}
        Btn(if(p.playing)D.ic_pause else D.ic_play,"播放或暂停",White){p.toggle()}
        Btn(D.ic_list_music,"队列",White){sheet="queue"}
    }
}
@Composable fun Ui.MediaRow(i:Item,index:Int=0,onClick:()->Unit,modifier:Modifier=Modifier,tail:@Composable ()->Unit){
    Row(modifier.fillMaxWidth().height(72.dp).motionClick(onClick=onClick),verticalAlignment=Alignment.CenterVertically){
        if(index>0)Label(index.toString(),14,Muted,mod=Modifier.width(26.dp))
        Box{
            Art(i,Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).clip(RoundedCornerShape(4.dp)).background(Ink.copy(alpha=.76f)).padding(3.dp)){
                if(i.id==db.current && p.playing) PlayingBars(White,12) else Glyph(if(i.video)D.ic_play else D.ic_audio_lines,null,White,11)
            }
        }
        Column(Modifier.weight(1f).padding(start=13.dp)){
            val titleTint by animateColorAsState(if(i.id==db.current)Hot else Ink,tween(250),label="current file")
            Label(i.title,16,titleTint,true)
            val at=if(page=="history")clock(db.position(i.id))+" / " else ""
            Label((if(i.video)"视频" else "音频")+" · "+i.ext+" · "+at+if(i.length>0)clock(i.length) else "待播放",12,Muted)
        }
        tail()
    }
}
