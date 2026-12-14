package org.shiguang.local

import android.content.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import org.json.*
import java.util.Locale

data class Item(val id:Int, val uri:String, val name:String, val video:Boolean, val length:Long, val wma:Boolean) {
    val title get() = name.substringBeforeLast('.').ifBlank { name }
    val ext get() = if(wma) "WMA" else name.substringAfterLast('.',if(video)"视频" else "音频").uppercase(Locale.ROOT)
    val art get() = if(video) 1 else listOf(0,3,2,4,5)[(id-1)%5]
}
data class Group(val name:String,val ids:List<Int> = emptyList())
fun clock(ms:Long):String {
    val s = ms.coerceAtLeast(0)/1000
    return if(s>=3600) "%d:%02d:%02d".format(Locale.ROOT,s/3600,s%3600/60,s%60)
           else "%02d:%02d".format(Locale.ROOT,s/60,s%60)
}
fun JSONArray.ids() = List(length()){getInt(it)}
fun groups(json:String):List<Group> = JSONArray(json).run {
    List(length()){ val row=getJSONArray(it); Group(row.getString(0),row.getJSONArray(1).ids()) }
}
fun encode(gs:List<Group>) = JSONArray().apply {
    gs.forEach { put(JSONArray().put(it.name).put(JSONArray(it.ids))) }
}.toString()
internal val audioExt = "mp3 m4a aac wav wma flac ogg opus oga amr mid midi aif aiff mka".split(" ")
internal val videoExt = "mp4 mov mkv webm 3gp 3gpp m4v ts avi mpg mpeg wmv".split(" ")

// Read metadata off the main thread. System providers sometimes label WMA as octet-stream.
fun inspect(ctx:Context,u:Uri):Item? {
    val resolver=ctx.contentResolver
    val local=u.scheme==ContentResolver.SCHEME_FILE
    val name=if(local) {
        val file=java.io.File(u.path ?:return null)
        if(!file.isFile || !file.canRead())return null
        file.name
    } else resolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if(it.moveToFirst()) it.getString(0) else null
    } ?: u.lastPathSegment?.substringAfterLast('/') ?: return null
    val ext=name.substringAfterLast('.',"").lowercase()
    val mime=if(local)"" else resolver.getType(u).orEmpty()
    val wma=ext=="wma" || mime.contains("x-ms-wma")
    if(!wma && ext !in audioExt && ext !in videoExt && !mime.startsWith("audio/") && !mime.startsWith("video/")) return null
    if(!local)resolver.takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION)
    var video=!wma && (ext in videoExt || mime.startsWith("video/"))
    var duration=0L
    runCatching {
        val mm=MediaMetadataRetriever()
        try {
            if(local)mm.setDataSource(u.path!!) else mm.setDataSource(ctx,u)
            duration=mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            if(!wma && mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes") video=true
        } finally { mm.release() }
    }
    if(wma && duration==0L) duration=runCatching { Wma.probe(ctx,u) }.getOrDefault(0L)
    return Item(0,u.toString(),name,video,duration,wma)
}
class Library(context:Context) {
    private val db=context.getSharedPreferences("library",Context.MODE_PRIVATE)
    private val session=context.getSharedPreferences("session",Context.MODE_PRIVATE)
    var items by mutableStateOf(JSONArray(db.getString("files","[]")).run {
        List(length()) { getJSONArray(it).run { Item(getInt(0),getString(1),getString(2),getBoolean(3),getLong(4),getBoolean(5)) } }
    })
        private set
    var folders by mutableStateOf(groups(db.getString("folders","[]")!!))
    var lists by mutableStateOf(groups(db.getString("lists","[]")!!))
    var history by mutableStateOf(JSONArray(session.getString("history","[]")).ids())
    var queue by mutableStateOf(JSONArray(session.getString("queue","[]")).ids())
    var order by mutableStateOf(JSONArray(session.getString("order","[]")).ids())
    var current by mutableIntStateOf(session.getInt("current",0))
    var mode by mutableIntStateOf(session.getInt("mode",0))
    var speed by mutableFloatStateOf(session.getFloat("speed",1f))
    val item get() = byId(current)
    fun byId(id:Int) = items.find{it.id==id}
    fun position(id:Int) = session.getLong("p$id",0)
    fun savePoint(pos:Long) {
        if(current>0) session.edit().putLong("p$current",pos).apply()
    }
    fun saveSession() {
        session.edit().putInt("current",current).putFloat("speed",speed).putInt("mode",mode)
            .putString("order",JSONArray(order).toString()).putString("queue",JSONArray(queue).toString())
            .putString("history",JSONArray(history).toString()).apply()
    }
    fun remember() { history=(listOf(current)+history.filter{it!=current}).take(200);saveSession() }
    fun reorder(nextMode:Int) {
        mode=nextMode
        order=when(mode) { 1->listOf(current)+queue.filter{it!=current}.shuffled(); 2->queue.reversed(); else->queue }
        saveSession()
    }
    fun saveGroups() { db.edit().putString("folders",encode(folders)).putString("lists",encode(lists)).apply() }
    private fun saveFiles() {
        val rows=JSONArray()
        items.forEach { rows.put(JSONArray().put(it.id).put(it.uri).put(it.name).put(it.video).put(it.length).put(it.wma)) }
        db.edit().putString("files",rows.toString()).apply()
    }
    fun add(rows:List<Item>):List<Int> {
        val added=mutableListOf<Item>()
        var next=(items.maxOfOrNull{it.id} ?: 0)+1
        // Match the same primary-storage file selected through SAF or direct browsing.
        // Prefer the durable SAF grant when both references exist.
        val map=items.associateBy{fileKey(it.uri)}.toMutableMap()
        val ids=rows.distinctBy{fileKey(it.uri)}.map { row ->
            val key=fileKey(row.uri)
            val old=map[key]
            if(old==null)row.copy(id=next++).also{added.add(it)}.id
            else {
                if(row.uri.startsWith("content:") && old.uri.startsWith("file:")) map[key]=row.copy(id=old.id)
                old.id
            }
        }
        items=added+items.map{map[fileKey(it.uri)] ?: it}
        saveFiles()
        return ids
    }
    fun length(id:Int,len:Long) {
        if(len>0 && byId(id)?.length!=len) {items=items.map{ if(it.id==id) it.copy(length=len) else it };saveFiles()}
    }
    fun assign(isFolder:Boolean,index:Int,ids:List<Int>) {
        val src=if(isFolder)folders else lists
        val out=src.mapIndexed { i,g ->
            when { i==index -> g.copy(ids=(g.ids+ids).distinct())
                isFolder -> g.copy(ids=g.ids-ids.toSet())
                else -> g }
        }
        if(isFolder) folders=out else lists=out
        saveGroups()
    }
}
