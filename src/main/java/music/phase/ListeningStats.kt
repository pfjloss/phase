package music.phase

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ListenStat(val id:String,val title:String,val artist:String,val plays:Int,val ms:Long)
data class ListenSnapshot(val months:Map<String,Map<String,ListenStat>> = emptyMap()){
    val totalMs:Long get(){
        var total=0L
        for(songs in months.values)for(stat in songs.values){
            total=if(stat.ms>0L && total>Long.MAX_VALUE-stat.ms)Long.MAX_VALUE else total+stat.ms
        }
        return total
    }
}

object ListeningStats {
    private data class MutableStat(var title:String,var artist:String,var plays:Int=0,var ms:Long=0)
    private data class PendingSave(val json:String,val version:Long)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val lock=Any()
    private val saveLock=Mutex()
    private val loaded=CompletableDeferred<Unit>()
    private val months=LinkedHashMap<String,LinkedHashMap<String,MutableStat>>()
    private val state=MutableStateFlow(ListenSnapshot())
    val data:StateFlow<ListenSnapshot> get()=state
    private val playingState=MutableStateFlow(false)
    val isPlaying:StateFlow<Boolean> get()=playingState
    private var file:File?=null
    private var opened=false
    private var version=0L
    private var savedVersion=0L

    fun open(context:Context){
        val target=File(context.applicationContext.filesDir,"listening_stats.json")
        val start=synchronized(lock){
            if(opened)false else {
                opened=true
                file=target
                true
            }
        }
        if(!start)return
        scope.launch {
            try{
                loadFrom(target)
            }finally{
                loaded.complete(Unit)
            }
        }
    }

    private fun loadFrom(target:File){
        val parsed=LinkedHashMap<String,LinkedHashMap<String,MutableStat>>()
        if(target.exists())try{
            val root=JSONObject(target.readText())
            val source=root.optJSONObject("months")?:JSONObject()
            for(month in source.keys()){
                val songs=source.optJSONObject(month)?:continue
                val entries=LinkedHashMap<String,MutableStat>()
                for(id in songs.keys()){
                    if(id.isBlank())continue
                    val item=songs.optJSONObject(id)?:continue
                    entries[id]=MutableStat(
                        item.optString("title","Sin título").ifBlank{"Sin título"},
                        item.optString("artist","Artista desconocido").ifBlank{"Artista desconocido"},
                        item.optInt("plays",0).coerceAtLeast(0),
                        item.optLong("ms",0L).coerceAtLeast(0))
                }
                if(entries.isNotEmpty())parsed[month]=entries
            }
        }catch(_:Exception){
            parsed.clear()
        }
        synchronized(lock){
            months.clear()
            months.putAll(parsed)
            state.value=snapshotLocked()
        }
    }

    private fun snapshotLocked():ListenSnapshot{
        val copy=LinkedHashMap<String,Map<String,ListenStat>>()
        for((month,songs) in months){
            if(songs.isEmpty())continue
            copy[month]=songs.mapValues{(id,s)->ListenStat(id,s.title,s.artist,s.plays,s.ms)}
        }
        return ListenSnapshot(copy)
    }

    private fun serializeLocked():String{
        val root=JSONObject()
        val all=JSONObject()
        for((month,songs) in months){
            if(songs.isEmpty())continue
            val entries=JSONObject()
            for((id,s) in songs){
                entries.put(id,JSONObject()
                    .put("title",s.title)
                    .put("artist",s.artist)
                    .put("plays",s.plays)
                    .put("ms",s.ms))
            }
            all.put(month,entries)
        }
        root.put("months",all)
        return root.toString()
    }

    private fun add(id:String,title:String,artist:String,listenedMs:Long,plays:Int){
        val ms=listenedMs.coerceAtLeast(0L)
        val count=plays.coerceAtLeast(0)
        if(id.isBlank() || (ms==0L && count==0))return
        val month=SimpleDateFormat("yyyy-MM",Locale.US).format(Date())
        scope.launch {
            loaded.await()
            val pending=synchronized(lock){
                val songs=months.getOrPut(month){LinkedHashMap()}
                val stat=songs.getOrPut(id){
                    MutableStat(title.ifBlank{"Sin título"},artist.ifBlank{"Artista desconocido"})
                }
                if(title.isNotBlank())stat.title=title
                if(artist.isNotBlank())stat.artist=artist
                stat.plays+=count
                stat.ms+=ms
                version++
                state.value=snapshotLocked()
                PendingSave(serializeLocked(),version)
            }
            save(pending)
        }
    }

    private suspend fun save(pending:PendingSave){
        saveLock.withLock {
            if(pending.version<=savedVersion)return
            val target=file?:return
            val temp=File(target.parentFile,"listening_stats.json.tmp")
            try{
                temp.writeText(pending.json)
                if(!temp.renameTo(target)){
                    target.delete()
                    temp.renameTo(target)
                }
                savedVersion=pending.version
            }catch(_:Exception){
                temp.delete()
            }
        }
    }

    // Real elapsed playback time for the active track, ignoring pauses and seeks.
    private var playing=false
    private var startedAt=0L
    private var listenMs=0L
    private var credited=false
    private var trackId=""
    private var trackTitle=""
    private var trackArtist=""
    private var trackDuration=0L

    private fun threshold(durationMs:Long)=when{
        durationMs<=0L->30_000L
        durationMs<10_000L->5_000L
        else->minOf(30_000L,durationMs/2)
    }

    private fun setPlaying(value:Boolean){
        playing=value
        playingState.value=value
    }

    private fun addLong(a:Long,b:Long)=if(b>0L && a>Long.MAX_VALUE-b)Long.MAX_VALUE else a+b
    private fun addPlays(a:Int,b:Int)=if(b>0 && a>Int.MAX_VALUE-b)Int.MAX_VALUE else a+b

    private fun filteredSnapshot(source:ListenSnapshot):ListenSnapshot{
        val copy=LinkedHashMap<String,Map<String,ListenStat>>()
        for((month,songs) in source.months){
            val eligible=songs.filterValues{it.plays>=1 && it.ms>0L}
            if(eligible.isNotEmpty())copy[month]=eligible
        }
        return ListenSnapshot(copy)
    }

    fun snapshotLive(nowElapsedMs:Long):ListenSnapshot=synchronized(lock){
        val raw=state.value
        val base=filteredSnapshot(raw)
        if(!playing || trackId.isBlank())return@synchronized base
        val elapsed=if(startedAt>0L && nowElapsedMs>startedAt)nowElapsedMs-startedAt else 0L
        val cap=if(trackDuration>0L)trackDuration else 15*60_000L
        val pending=elapsed.coerceAtMost(cap)
        val previewPlays=if(!credited && addLong(listenMs,pending)>=threshold(trackDuration))1 else 0
        if(pending<=0L && previewPlays==0)return@synchronized base
        val month=SimpleDateFormat("yyyy-MM",Locale.US).format(Date())
        val monthSongs=raw.months[month]
        val existing=monthSongs?.get(trackId)
        val title=when{
            trackTitle.isNotBlank()->trackTitle
            existing!=null->existing.title
            else->"Sin título"
        }
        val artist=when{
            trackArtist.isNotBlank()->trackArtist
            existing!=null->existing.artist
            else->"Artista desconocido"
        }
        val ms=addLong(existing?.ms?:0L,pending)
        val plays=addPlays(existing?.plays?:0,previewPlays)
        if(existing!=null && ms==existing.ms && plays==existing.plays &&
            title==existing.title && artist==existing.artist)return@synchronized base
        val updatedMonths=LinkedHashMap(raw.months)
        val updatedSongs=LinkedHashMap(monthSongs?:emptyMap())
        updatedSongs[trackId]=ListenStat(trackId,title,artist,plays,ms)
        updatedMonths[month]=updatedSongs
        filteredSnapshot(ListenSnapshot(updatedMonths))
    }

    private fun flushActive(now:Long,reset:Boolean){
        var delta=0L
        if(playing && startedAt>0L){
            delta=(now-startedAt).coerceAtLeast(0L)
            startedAt=now
        }
        if(delta>0L){
            val cap=if(trackDuration>0L)trackDuration else 15*60_000L
            delta=delta.coerceAtMost(cap)
            listenMs+=delta
            var plays=0
            if(!credited && trackId.isNotBlank() && listenMs>=threshold(trackDuration)){
                credited=true
                plays=1
            }
            if(trackId.isNotBlank())add(trackId,trackTitle,trackArtist,delta,plays)
        }else if(!credited && trackId.isNotBlank() && listenMs>=threshold(trackDuration)){
            credited=true
            add(trackId,trackTitle,trackArtist,0L,1)
        }
        if(reset){
            setPlaying(false)
            startedAt=0L
            listenMs=0L
            credited=false
            trackId=""
            trackTitle=""
            trackArtist=""
            trackDuration=0L
        }
    }

    fun onState(playingNow:Boolean,id:String,title:String,artist:String,durationMs:Long,ended:Boolean=false){
        val now=SystemClock.elapsedRealtime()
        synchronized(lock){
            val nextId=id.trim()
            if(nextId.isNotEmpty() && trackId.isNotEmpty() && nextId!=trackId)flushActive(now,reset=true)
            if(nextId.isEmpty()){
                if(!playingNow && playing){
                    flushActive(now,reset=ended)
                    setPlaying(false)
                    startedAt=0L
                }
                return
            }
            if(trackId.isEmpty())trackId=nextId
            if(nextId==trackId){
                if(title.isNotBlank())trackTitle=title
                if(artist.isNotBlank())trackArtist=artist
                if(durationMs>0L)trackDuration=durationMs
            }
            if(playingNow){
                if(!playing){
                    setPlaying(true)
                    startedAt=now
                }
            }else if(playing){
                flushActive(now,reset=ended)
                setPlaying(false)
                startedAt=0L
            }
        }
    }

    fun onTransition(nextId:String="",nextTitle:String="",nextArtist:String=""){
        val now=SystemClock.elapsedRealtime()
        synchronized(lock){
            val wasPlaying=playing
            flushActive(now,reset=true)
            val id=nextId.trim()
            if(wasPlaying && id.isNotEmpty()){
                setPlaying(true)
                startedAt=now
                trackId=id
                trackTitle=nextTitle
                trackArtist=nextArtist
            }
        }
    }

    fun flush(){
        synchronized(lock){flushActive(SystemClock.elapsedRealtime(),reset=true)}
    }
}
