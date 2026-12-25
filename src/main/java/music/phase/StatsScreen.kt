package music.phase

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val StatsCardColor=Color(0xB00E4F43)
private val StatsBorder=Color.White.copy(alpha=.19f)

private data class ArtistStat(val name:String,val ms:Long,val plays:Int)
private data class StatsAggregate(val songs:List<ListenStat>,val artists:List<ArtistStat>,val totalMs:Long,val totalPlays:Int)
private data class StatsView(val aggregate:StatsAggregate,val playable:List<Song>,val positions:Map<String,Int>)

@Composable
internal fun ListeningStatsScreen(songs:Map<String,Song>,hazeState:HazeState?=null,back:()->Unit){
    val persisted by ListeningStats.data.collectAsStateWithLifecycle()
    val playing by ListeningStats.isPlaying.collectAsStateWithLifecycle()
    val nowState=Audio.now.collectAsStateWithLifecycle()
    val activeId by remember{derivedStateOf{nowState.value.id}}
    val running by remember{derivedStateOf{nowState.value.running}}
    var snapshot by remember{mutableStateOf<ListenSnapshot?>(null)}
    LaunchedEffect(persisted,playing){
        snapshot=withContext(Dispatchers.Default){ListeningStats.snapshotLive(SystemClock.elapsedRealtime())}
    }
    LaunchedEffect(playing){
        while(playing){
            delay(1000L)
            snapshot=withContext(Dispatchers.Default){ListeningStats.snapshotLive(SystemClock.elapsedRealtime())}
        }
    }
    var all by rememberSaveable{mutableStateOf(false)}
    val monthKey=remember{SimpleDateFormat("yyyy-MM",Locale.US).format(Date())}
    val view by produceState<StatsView?>(null,snapshot,monthKey,all,songs){
        val live=snapshot?:return@produceState
        value=withContext(Dispatchers.Default){
            val aggregate=aggregateStats(live,monthKey,all)
            val playable=aggregate.songs.mapNotNull{songs[it.id]}
            StatsView(aggregate,playable,playable.withIndex().associate{it.value.id to it.index})
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal=16.dp)){
        Row(Modifier.fillMaxWidth().height(72.dp),verticalAlignment=Alignment.CenterVertically){
            HeaderBack(back,hazeState)
            Line(stringResource(R.string.stats_title),26,true)
        }
        StatsFilter(all){all=it}
        val data=view
        LazyColumn(Modifier.fillMaxSize().weight(1f),
            contentPadding=PaddingValues(top=16.dp,bottom=184.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(data!=null){
                val aggregate=data.aggregate
                item(key="summary",contentType="summary"){
                    SummaryCard(aggregate,playing)
                }
                if(aggregate.songs.isEmpty()){
                    item(key="empty",contentType="empty"){
                        EmptyStats(all)
                    }
                }else{
                    item(key="songs/title",contentType="section"){
                        StatsHeading(stringResource(R.string.stats_top_songs))
                    }
                    itemsIndexed(aggregate.songs,key={_,s->"song/${s.id}"},contentType={_,_->"statSong"}){index,song->
                        val position=data.positions[song.id]?:-1
                        StatSongRow(index+1,song,song.id==activeId,running,Modifier.animateItem(
                            fadeInSpec=tween(350),placementSpec=tween(350),fadeOutSpec=tween(350))){
                            if(position>=0)Audio.select(data.playable,position)
                        }
                    }
                    if(aggregate.artists.isNotEmpty()){
                        item(key="artists/title",contentType="section"){
                            StatsHeading(stringResource(R.string.stats_top_artists))
                        }
                        itemsIndexed(aggregate.artists,key={_,a->"artist/${a.name}"},contentType={_,_->"statArtist"}){index,artist->
                            StatArtistRow(index+1,artist,Modifier.animateItem(
                                fadeInSpec=tween(350),placementSpec=tween(350),fadeOutSpec=tween(350)))
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun StatsFilter(all:Boolean,change:(Boolean)->Unit){
    val ink=colors.onSurface
    Row(Modifier.clip(capsule).background(ink.copy(alpha=.06f))
        .border(1.dp,ink.copy(alpha=.16f),capsule).padding(4.dp),
        horizontalArrangement=Arrangement.spacedBy(4.dp)){
        StatsFilterOption(stringResource(R.string.stats_filter_month),!all){change(false)}
        StatsFilterOption(stringResource(R.string.stats_filter_all),all){change(true)}
    }
}

@Composable private fun StatsFilterOption(label:String,selected:Boolean,click:()->Unit){
    Box(Modifier.clip(capsule)
        .background(if(selected)colors.primary.copy(alpha=.22f) else Color.Transparent)
        .tactile(click)
        .padding(horizontal=16.dp,vertical=8.dp),contentAlignment=Alignment.Center){
        Text(label,style=MaterialTheme.typography.labelLarge,
            color=if(selected)colors.onSurface else muted,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable private fun SummaryCard(aggregate:StatsAggregate,isPlaying:Boolean){
    val shape=RoundedCornerShape(24.dp)
    val summaryTransition:AnimatedContentTransitionScope<String>.() -> ContentTransform={
        (slideInVertically(animationSpec=tween(350),initialOffsetY={it})+fadeIn(tween(350))) togetherWith
            (slideOutVertically(animationSpec=tween(350),targetOffsetY={-it})+fadeOut(tween(350)))
    }
    Column(Modifier.fillMaxWidth().clip(shape).background(StatsCardColor)
        .border(1.dp,StatsBorder,shape).padding(horizontal=20.dp,vertical=18.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(stringResource(R.string.stats_minutes_heard),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,
                color=Color.White.copy(alpha=.78f))
            AnimatedVisibility(visible=isPlaying,enter=fadeIn(),exit=fadeOut()){
                LiveAudioSignal(color=Color.White.copy(alpha=.78f),isPlaying=isPlaying)
            }
        }
        Spacer(Modifier.height(4.dp))
        AnimatedContent(targetState=summaryTime(aggregate.totalMs),transitionSpec=summaryTransition,
            label="summaryTime"){value->
            Text(value,style=MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings="tnum"),
                color=Color.White)
        }
        Spacer(Modifier.height(6.dp))
        AnimatedContent(targetState=aggregate.totalPlays,transitionSpec={
            (slideInVertically(animationSpec=tween(350),initialOffsetY={it})+fadeIn(tween(350))) togetherWith
                (slideOutVertically(animationSpec=tween(350),targetOffsetY={-it})+fadeOut(tween(350)))
        },label="summaryPlays"){plays->
            Text(pluralStringResource(R.plurals.stats_plays, plays, plays),
                style=TimeStyle.copy(fontFeatureSettings="tnum"),color=Color.White.copy(alpha=.78f))
        }
    }
}

@Composable private fun StatsHeading(text:String){
    Text(text,Modifier.fillMaxWidth().padding(top=12.dp,bottom=2.dp),
        style=MaterialTheme.typography.titleLarge,color=colors.onSurface,
        maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable private fun EmptyStats(all:Boolean){
    Column(Modifier.fillMaxWidth().padding(top=40.dp,bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(10.dp)){
        Icon(RIcons.BarChart,null,Modifier.size(48.dp),muted)
        Text(stringResource(if(all)R.string.stats_empty_all else R.string.stats_empty_month),
            style=MaterialTheme.typography.titleMedium,color=colors.onSurface)
        Text(stringResource(R.string.stats_empty_hint),style=MaterialTheme.typography.bodyMedium,
            color=muted,textAlign=TextAlign.Center)
    }
}

@Composable private fun StatSongRow(rank:Int,stat:ListenStat,active:Boolean,isPlaying:Boolean,modifier:Modifier=Modifier,play:()->Unit){
    Row(modifier.fillMaxWidth().heightIn(min=64.dp).clip(RoundedCornerShape(14.dp)).tactile(play)
        .padding(horizontal=4.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
        Text("$rank",Modifier.width(24.dp),style=TimeStyle,color=muted)
        Art(stat.id,Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(start=12.dp,end=8.dp)){
            Text(displayTitle(stat.title),style=MaterialTheme.typography.bodyLarge,
                fontWeight=if(active)FontWeight.SemiBold else FontWeight.Medium,
                color=if(active)accent else colors.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Line(displayArtist(stat.artist),14,color=colors.secondary)
        }
        if(active){
            LiveAudioSignal(color=accent,isPlaying=isPlaying,modifier=Modifier.padding(end=10.dp))
        }
        Column(horizontalAlignment=Alignment.End){
            Text(pluralStringResource(R.plurals.stats_plays, stat.plays, stat.plays),
                style=TimeStyle,color=colors.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(minutesLabel(stat.ms),style=TimeStyle,color=muted)
        }
    }
}

@Composable private fun StatArtistRow(rank:Int,stat:ArtistStat,modifier:Modifier=Modifier){
    Row(modifier.fillMaxWidth().heightIn(min=56.dp).padding(horizontal=4.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically){
        Text("$rank",Modifier.width(24.dp),style=TimeStyle,color=muted)
        Column(Modifier.weight(1f).padding(start=0.dp,end=8.dp)){
            Text(displayArtist(stat.name),style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.Medium,
                color=colors.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(pluralStringResource(R.plurals.stats_plays, stat.plays, stat.plays),
                style=TimeStyle,color=muted)
        }
        Text(minutesLabel(stat.ms),style=TimeStyle,color=colors.onSurface)
    }
}

private fun aggregateStats(snapshot:ListenSnapshot,monthKey:String,all:Boolean):StatsAggregate{
    val entries=LinkedHashMap<String,MutableListen>()
    val months=if(all)snapshot.months.toSortedMap() else snapshot.months.filterKeys{it==monthKey}
    for((_,songs) in months){
        for((id,stat) in songs){
            val sum=entries.getOrPut(id){MutableListen(id,stat.title,stat.artist)}
            if(stat.title.isNotBlank())sum.title=stat.title
            if(stat.artist.isNotBlank())sum.artist=stat.artist
            sum.plays+=stat.plays
            sum.ms+=stat.ms
        }
    }
    val songs=entries.values.filter{it.plays>=1 && it.ms>0L}
        .map{ListenStat(it.id,it.title,it.artist,it.plays,it.ms)}
        .sortedWith(compareByDescending<ListenStat>{it.plays}
            .thenByDescending{it.ms}
            .thenBy{it.title.lowercase(Locale.ROOT)})
    val artists=LinkedHashMap<String,MutableArtist>()
    for(song in songs){
        val name=song.artist.ifBlank{"Artista desconocido"}
        val sum=artists.getOrPut(name){MutableArtist(name)}
        sum.ms+=song.ms
        sum.plays+=song.plays
    }
    val rankedArtists=artists.values.map{ArtistStat(it.name,it.ms,it.plays)}
        .filter{it.plays>=1 && it.ms>0L}
        .sortedWith(compareByDescending<ArtistStat>{it.ms}
            .thenByDescending{it.plays}
            .thenBy{it.name.lowercase(Locale.ROOT)})
    return StatsAggregate(songs,rankedArtists,entries.values.sumOf{it.ms},entries.values.sumOf{it.plays})
}

private class MutableListen(val id:String,var title:String,var artist:String,var plays:Int=0,var ms:Long=0)
private class MutableArtist(val name:String,var ms:Long=0,var plays:Int=0)

private fun minutesLabel(ms:Long):String{
    val minutes=ms/60_000L
    return if(minutes>0)"$minutes min" else "${(ms/1000L).coerceAtLeast(1L)} s"
}

private fun summaryTime(ms:Long):String{
    val totalMinutes=ms/60_000L
    if(ms>0L && totalMinutes==0L)return "${(ms/1000L).coerceAtLeast(1L)} s"
    val hours=totalMinutes/60
    val minutes=totalMinutes%60
    return if(hours>0)"$hours h $minutes min" else "$minutes min"
}
