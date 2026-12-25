package music.phase

import android.net.Uri
import android.os.SystemClock
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.*
import androidx.media3.common.Player as AudioPlayer
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.random.Random

object Player {
    init {System.loadLibrary("queue")}
    external fun shuffle(order:IntArray,current:Int,seed:Long)
}
data class Now(val id:String="",val title:String="",val artist:String="",val running:Boolean=false,
               val mix:Boolean=false,val repeat:Int=0,val quality:String="",val error:Boolean=false)
object Audio {
    val now=MutableStateFlow(Now())
    var engine:ExoPlayer?=null
    // Keep only edited/restored labels, not the entire library, in the service.
    private val labels=mutableMapOf<String,Pair<String,String>>()
    fun syncCatalog(songs:Map<String,Song>,edited:Set<String>){
        for(id in labels.keys+edited){
            val song=songs[id]?:continue
            labels[id]=song.title to song.artist
        }
        now.update{current->withLabels(current)}
    }
    fun withLabels(current:Now):Now{
        val (title,artist)=labels[current.id]?:return current
        return current.copy(title=title,artist=artist)
    }
    internal var setTimer:((Int)->Unit)?=null
    internal val remaining=MutableStateFlow<Long?>(null)
    internal val stopAtTrackEnd=MutableStateFlow(false)
    private var job:Job?=null
    internal fun item(s:Song)=MediaItem.Builder().setMediaId(s.id).setUri(Uri.parse(s.id))
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist)
                        .setArtworkUri(s.album.takeIf{it>0}?.let{Uri.parse("content://media/external/audio/albumart/$it")})
                        .build()).build()
    // UI lists are immutable snapshots. Do not retain a whole screen's catalog in the service.
    private var source=java.lang.ref.WeakReference<List<Song>>(null)
    fun invalidateSource(){source.clear()}
    fun select(songs:List<Song>,index:Int){
        val ex=engine?:return
        job?.cancel()
        if(source.get()===songs && ex.mediaItemCount==songs.size &&
            ex.getMediaItemAt(index).mediaId==songs[index].id){
            ex.seekToDefaultPosition(index)
            if(ex.shuffleModeEnabled)shuffle(true)
            if(ex.playbackState==AudioPlayer.STATE_IDLE)ex.prepare()
            ex.play()
            return
        }
        job=Store.jobs.launch {
            val items=songs.map { s->
                ensureActive()
                item(s)
            }
            withContext(Dispatchers.Main){
                if(ex===engine){
                    ex.setMediaItems(items,index,0)
                    if(ex.shuffleModeEnabled)shuffle(true)
                    ex.prepare();ex.play()
                    source=java.lang.ref.WeakReference(songs)
                }
            }
        }
    }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun shuffle(on:Boolean){
        val ex=engine?:return
        if(on){
            val n=ex.mediaItemCount
            val start=ex.currentMediaItemIndex
            val seed=Random.nextLong()
            val order=IntArray(n)
            Player.shuffle(order,start,seed)
            ex.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order,seed))
        }
        ex.shuffleModeEnabled=on
    }
    fun toggle(){
        engine?.run{
            if(isPlaying)pause() else {
                if(playbackState==AudioPlayer.STATE_ENDED)seekToDefaultPosition()
                if(playbackState==AudioPlayer.STATE_IDLE)prepare()
                play()
            }
        }
    }
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Playback:MediaSessionService(){
    private lateinit var session:MediaSession
    private val timerScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var countdown:Job?=null
    private fun schedule(minutes:Int){
        countdown?.cancel()
        countdown=null
        Audio.remaining.value=null
        val engine=Audio.engine
        val atEnd=minutes<0 && engine?.currentMediaItem!=null
        Audio.stopAtTrackEnd.value=atEnd
        engine?.pauseAtEndOfMediaItems=atEnd
        if(minutes<=0 || engine==null)return
        val deadline=SystemClock.elapsedRealtime()+minutes*60_000L
        countdown=timerScope.launch{
            while(isActive){
                val left=deadline-SystemClock.elapsedRealtime()
                if(left<=0)break
                Audio.remaining.value=left
                delay(minOf(left,1000L))
            }
            Audio.remaining.value=null
            if(Audio.engine===engine)engine.pause()
        }
    }
    override fun onCreate(){
        super.onCreate()
        Store.open(this)
        ListeningStats.open(this)
        val ex=ExoPlayer.Builder(this,DefaultRenderersFactory(this).setEnableAudioFloatOutput(true))
            .setAudioAttributes(AudioAttributes.DEFAULT,true).setHandleAudioBecomingNoisy(true)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5000,18000,500,1200).build())
            .build()
        Audio.engine=ex
        Audio.setTimer=::schedule
        ex.addListener(object:AudioPlayer.Listener{
            var heard=""
            private val failed=mutableSetOf<String>()
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
                if(Audio.stopAtTrackEnd.value && reason==AudioPlayer.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
                    schedule(0)
            }
            override fun onPlaybackStateChanged(playbackState:Int){
                if(Audio.stopAtTrackEnd.value && playbackState==AudioPlayer.STATE_ENDED){
                    schedule(0)
                    ex.pause()
                }
            }
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                val metadata=mediaItem?.mediaMetadata
                ListeningStats.onTransition(mediaItem?.mediaId.orEmpty(),metadata?.title?.toString().orEmpty(),
                    metadata?.artist?.toString().orEmpty())
                if(!Audio.stopAtTrackEnd.value)return
                schedule(0)
                if(reason==AudioPlayer.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason==AudioPlayer.MEDIA_ITEM_TRANSITION_REASON_REPEAT)ex.pause()
            }
            override fun onTimelineChanged(timeline:Timeline,reason:Int){
                if(reason==AudioPlayer.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED){
                    Audio.invalidateSource()
                    failed.clear()
                }
            }
            override fun onPlayerError(error:PlaybackException){
                // Only recover from file/decoding errors. Preserve focus and user pauses.
                if(error.errorCode !in 2000..4999 || !ex.playWhenReady)return
                val id=ex.currentMediaItem?.mediaId?:return
                failed.add(id)
                // Wait for ExoPlayer to finish entering STATE_IDLE before preparing.
                android.os.Handler(ex.applicationLooper).post {
                    if(Audio.engine!==ex || ex.playerError!==error || !ex.playWhenReady ||
                        ex.currentMediaItem?.mediaId!=id)return@post
                    val next=ex.nextMediaItemIndex
                    if(next==C.INDEX_UNSET || ex.getMediaItemAt(next).mediaId in failed){
                        failed.clear()
                        return@post
                    }
                    ex.seekToDefaultPosition(next)
                    ex.prepare()
                }
            }
            override fun onEvents(player:AudioPlayer,events:AudioPlayer.Events){
                val id=ex.currentMediaItem?.mediaId.orEmpty()
                val metadata=ex.currentMediaItem?.mediaMetadata
                ListeningStats.onState(ex.isPlaying,id,metadata?.title?.toString().orEmpty(),
                    metadata?.artist?.toString().orEmpty(),ex.duration.takeIf{it>0L}?:0L,
                    ex.playbackState==AudioPlayer.STATE_ENDED)
                if(ex.isPlaying)failed.clear()
                if(ex.isPlaying && id.isNotEmpty() && heard!=id){
                    heard=id; Store.record(id)
                }
                val format=ex.audioFormat
                val type=when(format?.sampleMimeType){
                    "audio/flac"->this@Playback.getString(R.string.quality_flac_lossless)
                    "audio/raw"->this@Playback.getString(R.string.quality_pcm_lossless)
                    else->""
                }
                val info=if(type.isNotEmpty() && format!=null && format.sampleRate>0)
                    this@Playback.getString(R.string.quality_with_rate,type,format.sampleRate) else type
                Audio.now.value=Audio.withLabels(Now(id,ex.mediaMetadata.title?.toString().orEmpty(),ex.mediaMetadata.artist?.toString().orEmpty(),
                    ex.isPlaying,ex.shuffleModeEnabled,ex.repeatMode,info,ex.playerError!=null))
            }
        })
        val launch=Intent(this,Main::class.java).addFlags(
            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pendingIntent=PendingIntent.getActivity(this,0,launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session=MediaSession.Builder(this,ex)
            .setSessionActivity(pendingIntent)
            .setBitmapLoader(NotificationArt(applicationContext))
            .build()
    }
    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
    override fun onDestroy(){
        Audio.invalidateSource()
        Audio.setTimer=null
        schedule(0)
        ListeningStats.flush()
        timerScope.cancel()
        Audio.engine=null;Audio.now.value=Now()
        session.player.release();session.release();super.onDestroy()
    }
}
