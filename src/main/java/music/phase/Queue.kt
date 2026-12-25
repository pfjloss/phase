package music.phase

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

// Keep timeline indices, including repeated occurrences of the same URI.
private fun ExoPlayer.order():List<Int>{
    if(!shuffleModeEnabled)return (0 until mediaItemCount).toList()
    val timeline=currentTimeline
    var i=timeline.getFirstWindowIndex(true)
    return buildList{
        while(i!=C.INDEX_UNSET && size<timeline.windowCount){
            add(i)
            i=timeline.getNextWindowIndex(i,MediaPlayer.REPEAT_MODE_OFF,true)
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun enqueue(song:Song,next:Boolean){
    val ex=Audio.engine?:return
    if(ex.mediaItemCount==0){Audio.select(listOf(song),0);return}
    val index=if(next)ex.currentMediaItemIndex+1 else ex.mediaItemCount
    val shuffled=if(ex.shuffleModeEnabled)ex.order() else null
    val current=ex.currentMediaItemIndex
    val ended=ex.playbackState==MediaPlayer.STATE_ENDED
    ex.addMediaItem(index,Audio.item(song))
    if(shuffled!=null){
        val order=shuffled.map{if(it>=index)it+1 else it}.toMutableList()
        order.add(if(next)shuffled.indexOf(current)+1 else order.size,index)
        ex.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(),Random.nextLong()))
    }
    if(ended){ex.seekToDefaultPosition(index);ex.prepare();ex.play()}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun QueueSheet(songs:Map<String,Song>,close:()->Unit){
    val ex=Audio.engine?:return
    val nowState=Audio.now.collectAsStateWithLifecycle()
    val running by remember{derivedStateOf{nowState.value.running}}
    var order by remember(ex){mutableStateOf(ex.order())}
    var current by remember(ex){mutableIntStateOf(ex.currentMediaItemIndex)}
    val state=rememberLazyListState(order.indexOf(current).coerceAtLeast(0))
    DisposableEffect(ex){
        val listener=object:MediaPlayer.Listener{
            override fun onEvents(player:MediaPlayer,events:MediaPlayer.Events){
                if(events.contains(MediaPlayer.EVENT_TIMELINE_CHANGED)||
                    events.contains(MediaPlayer.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))order=ex.order()
                current=ex.currentMediaItemIndex
                if(order.isEmpty())close()
            }
        }
        ex.addListener(listener)
        onDispose{ex.removeListener(listener)}
    }
    PhaseSheet(close){
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)){
            Line(stringResource(R.string.queue_title),22,true)
            Spacer(Modifier.height(12.dp))
            LazyColumn(state=state,modifier=Modifier.fillMaxWidth().fillMaxHeight(.72f)){
                items(order,key={it},contentType={"queue"}){i->
                    if(i<ex.mediaItemCount){
                        val item=ex.getMediaItemAt(i)
                        val local=songs[item.mediaId]
                        Row(Modifier.fillMaxWidth().tactile{
                            if(i<ex.mediaItemCount){
                                ex.seekToDefaultPosition(i)
                                if(ex.playbackState==MediaPlayer.STATE_IDLE)ex.prepare()
                                ex.play()
                                close()
                            }
                        }.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                            Art(item.mediaId,Modifier.size(48.dp))
                            Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Line(displayTitle(local?.title?:item.mediaMetadata.title?.toString().orEmpty()),16,i==current)
                                Line(displayArtist(local?.artist?:item.mediaMetadata.artist?.toString().orEmpty()),14,color=colors.secondary)
                            }
                            if(i==current)LiveAudioSignal(color=accent,isPlaying=running,modifier=Modifier.padding(end=4.dp))
                            Btn(RIcons.RemoveCircleOutline,stringResource(R.string.queue_remove),22,muted){
                                if(i<ex.mediaItemCount)ex.removeMediaItem(i)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val infoIcon=glyph("Info","M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 M12 11 V16 M12 7.5 V8.1")
private val artistIcon=glyph("Artist","M16 8 A4 4 0 1 1 8 8 A4 4 0 1 1 16 8 M4.5 20.5 C4.5 16.2 7.8 13.8 12 13.8 C16.2 13.8 19.5 16.2 19.5 20.5")

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun SongActions(song:Song,index:LibraryIndex,currentAlbumId:Long?,remove:(()->Unit)?,
    close:()->Unit,choose:()->Unit,metadata:()->Unit,timer:(()->Unit)?,navigate:(String)->Unit){
    val album=index.albums[song.albumKey]?.takeIf{it.visible}
    val credit=listOfNotNull(song.artist,song.albumArtist).firstOrNull{
        it!="Artista desconocido"&&index.artists.containsKey(it)
    }
    val dark=colors.background.luminance()<.5f
    val danger=if(dark) Color(0xFFFF9A94) else Color(0xFFB83A2E)
    PhaseSheet(close){
        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter){
            Column(Modifier.widthIn(max=480.dp).fillMaxWidth().padding(bottom=12.dp)){
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=2.dp,bottom=14.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    Art(song.id,Modifier.size(48.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(displayTitle(song.title),style=MaterialTheme.typography.titleMedium,color=colors.onSurface,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(song.artist.isNotBlank())Text(displayArtist(song.artist),style=MaterialTheme.typography.bodyMedium,color=colors.secondary,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal=20.dp),thickness=.5.dp,
                    color=colors.outlineVariant.copy(alpha=.6f))
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=6.dp)){
                    @Composable fun action(label:String,icon:ImageVector,destructive:Boolean=false,run:()->Unit){
                        val ink=if(destructive)danger else colors.onSurface
                        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).tactile(run).padding(horizontal=12.dp,vertical=4.dp),
                            verticalAlignment=Alignment.CenterVertically){
                            Icon(icon,null,Modifier.size(20.dp),if(destructive)ink else muted)
                            Spacer(Modifier.width(16.dp))
                            Text(label,style=MaterialTheme.typography.bodyLarge,
                                fontWeight=if(destructive)FontWeight.Medium else FontWeight.Normal,
                                color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    action(stringResource(R.string.play_next),RIcons.PlayArrow){enqueue(song,true);close()}
                    action(stringResource(R.string.add_to_queue),RIcons.QueueMusic){enqueue(song,false);close()}
                    PhaseMenuDivider(12.dp)
                    action(stringResource(R.string.add_to_list),RIcons.AddCircleOutline){choose()}
                    action(stringResource(R.string.info_metadata),infoIcon){metadata()}
                    if(timer!=null)action(stringResource(R.string.timer_title),timerIcon){timer()}
                    if(album!=null && album.albumId!=currentAlbumId || credit!=null){
                        PhaseMenuDivider(12.dp)
                        if(album!=null && album.albumId!=currentAlbumId)action(stringResource(R.string.go_to_album),albumIcon){
                            navigate("album/"+album.albumId)
                        }
                        if(credit!=null)action(stringResource(R.string.go_to_artist),artistIcon){navigate("artist/"+credit)}
                    }
                    if(remove!=null){
                        PhaseMenuDivider(12.dp)
                        action(stringResource(R.string.remove_from_list),RIcons.DeleteOutline,true){remove();close()}
                    }
                }
            }
        }
    }
}

@Composable internal fun TimerEntry(open:()->Unit){
    val time by Audio.remaining.collectAsStateWithLifecycle()
    val end by Audio.stopAtTrackEnd.collectAsStateWithLifecycle()
    val seconds=((time?:0)+999)/1000
    val state=when{
        end->stringResource(R.string.timer_end_of_song)
        time==null->stringResource(R.string.timer_off)
        else->"%02d:%02d".format(seconds/60,seconds%60)
    }
    SettingRow(timerIcon,stringResource(R.string.timer_title),subtitle=state,modifier=Modifier.tactile(open),
        trailing={Icon(RIcons.ArrowBack,null,Modifier.size(18.dp).graphicsLayer{scaleX=-1f},muted)})
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TimerSheet(close:()->Unit){
    val time by Audio.remaining.collectAsStateWithLifecycle()
    val end by Audio.stopAtTrackEnd.collectAsStateWithLifecycle()
    val now by Audio.now.collectAsStateWithLifecycle()
    PhaseSheet(close){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=24.dp)){
            Line(stringResource(R.string.timer_title),24,true)
            if(time!=null){
                val seconds=((time?:0)+999)/1000
                Text(stringResource(R.string.timer_pause_countdown,seconds/60,seconds%60),style=TimeStyle,color=muted)
            }
            for(minutes in listOf(0,15,30,45,60,-1)){
                val label=when(minutes){
                    0->stringResource(R.string.timer_off)
                    -1->stringResource(R.string.timer_at_track_end)
                    else->stringResource(R.string.timer_minutes,minutes)
                }
                TextButton(onClick={Audio.setTimer?.invoke(minutes);close()},
                    enabled=minutes>=0||now.id.isNotBlank(),modifier=Modifier.fillMaxWidth()){
                    Box(Modifier.weight(1f)){Line(label,color=if(minutes<0&&now.id.isBlank())muted else colors.onSurface)}
                    if((minutes==0 && !end && time==null)||(minutes<0 && end))Icon(RIcons.Check,null)
                }
            }
        }
    }
}
