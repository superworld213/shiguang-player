package org.shiguang.local

import android.Manifest
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import java.io.File
import org.shiguang.local.R.drawable as D

internal fun fileKey(value:String):String {
    val u=Uri.parse(value)
    if(u.scheme=="file")return u.path ?: value
    if(u.authority=="com.android.externalstorage.documents") {
        val id=runCatching{DocumentsContract.getDocumentId(u)}.getOrNull()
        if(id!=null && id.startsWith("primary:"))return File(Environment.getExternalStorageDirectory(),id.substringAfter(':')).path
    }
    return value
}
internal fun canBrowse(c:Context) = if(Build.VERSION.SDK_INT>=30) Environment.isExternalStorageManager()
    else c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED

private fun volumes(c:Context):List<Pair<String,File>> {
    val all=mutableListOf("内部存储" to Environment.getExternalStorageDirectory())
    if(Build.VERSION.SDK_INT>=30) {
        c.getSystemService(StorageManager::class.java).storageVolumes.forEach { vol->
            if(!vol.isPrimary)vol.directory?.let {all.add(vol.getDescription(c) to it)}
        }
    }
    return all.distinctBy{it.second.path}
}

private data class Entry(val file:File,val dir:Boolean,val length:Long)
private fun listDir(root:File,dir:File):List<Entry>? {
    val prefix=root.canonicalPath+File.separator
    val children=dir.listFiles() ?:return null
    return children.mapNotNull { f->
        runCatching {
            if(!f.canonicalPath.startsWith(prefix) || f.canonicalPath!=f.absolutePath) return@runCatching null
            if(f.isDirectory) Entry(f,true,0)
            else if(f.isFile && f.extension.lowercase().let{it in audioExt || it in videoExt}) Entry(f,false,f.length())
            else null
        }.getOrNull()
    }.sortedWith(compareByDescending<Entry>{it.dir}.thenBy{it.file.name.lowercase()})
}
@Composable fun Ui.FileBrowser(host:MainActivity) {
    var allowed by remember { mutableStateOf(canBrowse(host)) }
    var denied by remember { mutableStateOf(false) }
    var generation by remember {mutableIntStateOf(0)}
    val roots=remember(allowed,generation){volumes(host)}
    var volume by remember {mutableIntStateOf(0)}
    val disk=roots.getOrNull(volume) ?: roots.first()
    val root=disk.second
    var path by remember(root){mutableStateOf(root)}
    var selected by remember(allowed){mutableStateOf(setOf<File>())}
    var entries by remember(path,allowed,generation){mutableStateOf<List<Entry>?>(null)}
    var loading by remember(path,allowed,generation){mutableStateOf(true)}
    val listState=rememberLazyListState()
    val arrival=remember {Animatable(1f)}
    var previous by remember{mutableStateOf(path)}
    val legacy=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->
        allowed=canBrowse(host);denied=!ok
    }
    DisposableEffect(host) {
        val observer=LifecycleEventObserver{_,e->
            if(e==Lifecycle.Event.ON_RESUME){allowed=canBrowse(host);generation++}
        }
        host.lifecycle.addObserver(observer)
        onDispose {host.lifecycle.removeObserver(observer)}
    }
    fun grant(){
        val pkg=Uri.parse("package:"+host.packageName)
        if(Build.VERSION.SDK_INT>=30){
            val opened=runCatching {host.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,pkg))}
            if(opened.isFailure)runCatching{host.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))}
                .onFailure{p.message("请在系统设置的特殊应用权限中允许拾光访问所有文件")}
        } else if(denied || allowed) {
            host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,pkg))
        } else legacy.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    fun up(){ if(!allowed || path==root)browsing=false else path=path.parentFile ?:root }
    BackHandler(enabled=browsing){if(!importing)up()}
    LaunchedEffect(path,allowed,generation){
        if(allowed) {
            val dir=path
            val fromParent=previous.path.length<dir.path.length
            val move=previous!=dir
            previous=dir
            entries=withContext(Dispatchers.IO){runCatching{listDir(root,dir)}.getOrNull()}
            loading=false
            listState.scrollToItem(0)
            if(move){
                arrival.snapTo(if(fromParent)0f else 2f)
                arrival.animateTo(1f,tween(335,easing=glide))
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=18.dp)){
        Row(Modifier.fillMaxWidth().height(66.dp),verticalAlignment=Alignment.CenterVertically){
            Btn(D.ic_arrow_left,"上一级"){up()}
            Label("本机文件",22,Ink,true,Modifier.weight(1f))
            if(allowed) Link("权限",D.ic_check,Teal){grant()}
        }
        if(!allowed) {
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xffe4efe9)).padding(22.dp)){
                Glyph(D.ic_folder,null,Color(0xff498a7b),45)
                Spacer(Modifier.height(14.dp))
                Label(if(Build.VERSION.SDK_INT>=30)"允许访问所有文件" else "允许读取存储空间",20,Ink,true)
                Spacer(Modifier.height(10.dp))
                Label(if(Build.VERSION.SDK_INT>=30)"在系统设置中为「拾光」开启「管理所有文件」，返回后即可浏览共享存储中的音频和视频。系统仍会限制部分目录。"
                    else "允许拾光读取存储空间后，即可浏览本机目录中的音频和视频。",15,Teal,lines=7)
                Spacer(Modifier.height(12.dp))
                Label("只读取你浏览的目录和选中的媒体，不修改或上传原文件。",14,Muted,lines=4)
                Spacer(Modifier.height(22.dp))
                Chip(if(Build.VERSION.SDK_INT>=30 || denied)"前往系统设置" else "允许读取"){grant()}
            }
            Spacer(Modifier.height(16.dp))
            Link("使用系统文件选择器",D.ic_file_plus,Teal){browsing=false;systemPick()}
        }else{
            if(roots.size>1) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                roots.forEachIndexed { i,v->Chip(v.first,bg=if(i==volume)Teal else Muted){volume=i} }
            }
            val relative=path.relativeTo(root).path
            val inFolder=entries.orEmpty().filterNot{it.dir}.map{it.file}
            val all=inFolder.isNotEmpty() && inFolder.all{it in selected}
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                Label(if(relative.isEmpty())disk.first else disk.first+" / "+relative.replace("/"," / "),14,Muted,mod=Modifier.weight(1f).motionClick{path=root},lines=3)
                if(inFolder.isNotEmpty())Link(if(all)"取消全选" else "本层全选",D.ic_check,Teal){
                    selected=if(all)selected-inFolder.toSet() else selected+inFolder
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()){
                if(loading)CircularProgressIndicator(Modifier.align(Alignment.Center))
                else if(entries.isNullOrEmpty())Label(if(entries==null)"系统限制访问此目录，请返回上一级" else "此目录没有子文件夹或可导入的音视频",14,Muted,mod=Modifier.align(Alignment.Center),lines=2)
                else LazyColumn(state=listState,modifier=Modifier.graphicsLayer{
                    translationX=(1f-arrival.value)*size.width*.21f
                    alpha=1f-kotlin.math.abs(1f-arrival.value)*.82f
                }){
                    items(entries.orEmpty(),key={it.file.path}){row->
                        val file=row.file
                        val checked=file in selected
                        val ext=file.extension.lowercase()
                        Row(Modifier.fillMaxWidth().heightIn(min=63.dp).motionClick{
                            if(row.dir)path=file else selected=if(checked)selected-file else selected+file
                        }.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(if(row.dir)Color(0xfff6eade) else Color(0xffe5eee9)),contentAlignment=Alignment.Center) {
                                Glyph(if(row.dir)D.ic_folder else if(ext in videoExt)D.ic_film else D.ic_audio_lines,null,if(row.dir)Color(0xffdf944e) else Teal)
                            }
                            Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                                Label(file.name,15,Ink,true,lines=2)
                                if(!row.dir)Label(ext.uppercase()+"  ·  "+android.text.format.Formatter.formatFileSize(host,row.length),12,Muted)
                            }
                            if(row.dir)Glyph(D.ic_chevron_right,null,Muted,19)
                            else MotionCheck(checked)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                Link("取消",D.ic_x){browsing=false}
                Chip("导入所选 (${selected.size})",D.ic_file_plus,bg=if(selected.isEmpty())Muted else Teal){
                    if(selected.isNotEmpty())importFiles(selected.map { Uri.fromFile(it) })
                }
            }
        }
    }
}
