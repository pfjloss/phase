package music.phase

import android.graphics.Bitmap
import android.media.MediaExtractor
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.random.Random

private const val ROOT="Biblioteca"
private const val ARTISTS="Artistas"
internal const val PLAYED_ALBUMS="Álbumes recientes"
private const val ALBUMS="Álbumes"
private const val SONGS="Canciones"
private const val LISTS="Listas"
private const val ARTIST="artist/"
private const val ALBUM="album/"
private val bottom=PaddingValues(bottom=176.dp)
private val artistSeparators=Regex("(?i)\\s*(?:,|;|&|\\bft\\b\\.?|\\bfeat\\b\\.?)\\s*")
private class ArtistBucket(val name:String){
    val albums=LinkedHashMap<Long,Album>()
    val tracks=LinkedHashMap<String,Song>()
}
private fun splitArtistNames(raw:String):List<String>{
    val text=raw.trim()
    if(text.isEmpty()||text=="Artista desconocido")return listOf(text)
    val parts=text.split(artistSeparators).map{it.trim()}.filter{it.isNotEmpty()}.distinct()
    return parts.ifEmpty{listOf(text)}
}
private fun groupedArtists(index:LibraryIndex):List<Artist>{
    val buckets=LinkedHashMap<String,ArtistBucket>()
    index.artists.values.forEach{artist->
        splitArtistNames(artist.name).forEach{name->
            val bucket=buckets.getOrPut(name.lowercase(Locale.ROOT)){ArtistBucket(name)}
            artist.tracks.forEach{bucket.tracks.putIfAbsent(it.id,it)}
            artist.albums.forEach{bucket.albums.putIfAbsent(it.albumId,it)}
        }
    }
    return buckets.values.map{Artist(it.name,it.albums.values.sortedByDescending{it.year},it.tracks.values.toList())}
        .sortedWith(compareBy<Artist>{it.name.lowercase(Locale.ROOT)})
}
private fun findArtist(grouped:List<Artist>,raw:String):Artist?=splitArtistNames(raw)
    .firstNotNullOfOrNull{name->grouped.firstOrNull{it.name.equals(name,true)}}

class LibraryNavigation(private val path:MutableState<ArrayList<String>>,val states:SaveableStateHolder){
    val page get()=path.value.last()
    val depth get()=path.value.size
    val canPop get()=path.value.size>1
    private val retired=mutableSetOf<String>()
    fun discardRetired(){
        retired.filterNot{it in path.value}.forEach{states.removeState(it)}
        retired.clear()
    }
    fun pop(){
        if(canPop){
            retired.add(page)
            path.value=ArrayList(path.value.dropLast(1))
        }
    }
    fun reset(){while(canPop)pop()}
    private var nextCoverTap=0L
    private var lastCoverFromHome=false
    fun openCover(id:Long,fromHome:Boolean=false,open:(String)->Unit=::push){
        val route=ALBUM+id
        val now=android.os.SystemClock.uptimeMillis()
        if(!fromHome && page==route)return
        if(fromHome==lastCoverFromHome && now<nextCoverTap)return
        lastCoverFromHome=fromHome
        nextCoverTap=now+250L
        open(route)
    }
    fun push(next:String){
        if(next in path.value){while(page!=next)pop()}
        else path.value=ArrayList(path.value+next)
    }
}
@Composable fun rememberLibraryNavigation():LibraryNavigation{
    val path=rememberSaveable{mutableStateOf(arrayListOf(ROOT))}
    val states=rememberSaveableStateHolder()
    return remember(path,states){LibraryNavigation(path,states)}
}

internal fun glyph(name:String,path:String)=ImageVector.Builder(name,24.dp,24.dp,24f,24f).apply {
    addPath(pathData=PathParser().parsePathString(path).toNodes(),stroke=SolidColor(Color.Black),
        strokeLineWidth=1.8f,strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
}.build()
internal val albumIcon=glyph("Album","M4 3 H20 Q21 3 21 4 V20 Q21 21 20 21 H4 Q3 21 3 20 V4 Q3 3 4 3 Z M17 12 A5 5 0 1 1 7 12 A5 5 0 1 1 17 12 M11.8 12 H12.2")
internal val sortIcon=glyph("Sort","M3 6 H21 M6 12 H18 M9 18 H15")
private val links=listOf(LISTS,ARTISTS,ALBUMS,SONGS)

@Composable private fun Hairline(){
    HorizontalDivider(thickness=0.5.dp,color=colors.outlineVariant)
}
@Composable internal fun Section(label:String,compact:Boolean=false,onClick:(()->Unit)?=null){
    Row(Modifier.then(if(compact) Modifier else Modifier.padding(top=20.dp,bottom=12.dp))
        .then(if(onClick!=null) Modifier.tactile(onClick) else Modifier),
        verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f,fill=false),
            style=MaterialTheme.typography.titleLarge,
            maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if(onClick!=null){
            Spacer(Modifier.width(4.dp))
            Icon(RIcons.ArrowBack,null,Modifier.size(18.dp).graphicsLayer{scaleX=-1f},muted)
        }
    }
}
@Composable private fun Link(label:String,detail:String,click:()->Unit){
    val press=remember{MutableInteractionSource()}
    Row(Modifier.fillMaxWidth().pressMotion(press,row=true)
        .clickable(interactionSource=press,indication=null,onClick=click).heightIn(min=56.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Box(Modifier.weight(1f)){Line(label,17)}
        Text(detail,style=TimeStyle,color=muted)
        Icon(RIcons.ArrowBack,null,Modifier.size(16.dp).graphicsLayer{scaleX=-1f},muted)
    }
    Hairline()
}

@Composable fun LibraryScreens(index:LibraryIndex,nav:LibraryNavigation,playing:String,
    isPlaying:Boolean,granted:Boolean,loading:Boolean,failed:Boolean,playedAlbums:List<Album>,lists:()->Unit,back:()->Unit,settings:()->Unit,
    retry:()->Unit,actions:(Song)->Unit,page:String,depth:Int,
    albumOrder:AlbumOrder,changeOrder:(AlbumOrder)->Unit,hazeState:HazeState?=null){
    val catalog=remember(index){groupedArtists(index)}
    val artist=if(page.startsWith(ARTIST))findArtist(catalog,page.removePrefix(ARTIST)) else null
    val album=page.removePrefix(ALBUM).toLongOrNull()?.let{index.albums[it]}
    nav.states.SaveableStateProvider(page){
        val order=if(page==ALBUMS)albumOrder else AlbumOrder.Recent
        var menu by remember{mutableStateOf(false)}
        val first=album?.tracks?.firstOrNull()?.id
        val cachedCover=if(first!=null)remember(first){cachedThumbnail(first)} else null
        val cover=if(first!=null)coverBitmap(first,960)?:cachedCover else null
        val albumList=if(album!=null)rememberLazyListState() else null
        Box(Modifier.fillMaxSize()){
            if(album!=null && albumList!=null){
                AlbumDetail(album,playing,isPlaying,actions,hazeState,cover,albumList){
                    val main=splitArtistNames(album.artist.ifBlank{"Artista desconocido"}).firstOrNull()
                    val target=if(main==null)album.artist else catalog.firstOrNull{it.name.equals(main,true)}?.name?:main
                    nav.push(ARTIST+target)
                }
            }
            Column(Modifier.fillMaxSize()
                .then(if(album==null) Modifier.statusBarsPadding().displayCutoutPadding() else Modifier)
                .padding(horizontal=if(album==null)16.dp else 0.dp)){
            Row(Modifier.fillMaxWidth()
                .then(if(album!=null) Modifier.statusBarsPadding().displayCutoutPadding() else Modifier)
                .padding(horizontal=if(album!=null)16.dp else 0.dp).height(72.dp),verticalAlignment=Alignment.CenterVertically){
                if(depth>1)HeaderBack(back,hazeState)
                val heading=when{
                    page.startsWith(ALBUM)->if(album!=null)displayAlbum(album.title) else stringResource(R.string.album)
                    page.startsWith(ARTIST)->if(artist!=null)displayArtist(artist.name) else stringResource(R.string.album_order_artist)
                    else->displayPageName(page)
                }
                Box(Modifier.weight(1f)){
                    Line(heading,if(depth>1)26 else 32,true,
                        modifier=if(page.startsWith(ALBUM))Modifier.phaseMarquee() else Modifier)
                }
                if(page==ALBUMS)Box{
                    TextButton({menu=true}){
                        Icon(sortIcon,null,Modifier.size(20.dp))
                        Spacer(Modifier.width(4.dp));Text(stringResource(order.labelRes))
                    }
                    PhaseDropdownMenu(menu,{menu=false},minWidth=228.dp){
                        AlbumOrder.entries.forEach{option->
                            PhaseMenuItem(stringResource(option.labelRes),selected=order==option){
                                changeOrder(option);menu=false
                            }
                        }
                    }
                }
                if(page==ROOT){
                    Spacer(Modifier.width(8.dp))
                    HeaderAction(RIcons.Settings,stringResource(R.string.settings),hazeState,settings)
                }
            }
            when{
                !granted||failed -> TextButton(retry){Text(stringResource(if(!granted)R.string.library_allow_music_access else R.string.library_retry_scan))}
                loading -> Line(stringResource(R.string.library_loading),15,color=muted)
                page==ARTISTS -> {
                    LazyColumn(contentPadding=bottom){
                        if(catalog.isEmpty())item(key=-1,contentType="empty"){Line(stringResource(R.string.library_no_artists),color=muted)}
                        items(catalog,key={it.name},contentType={"artist"}){a->
                            Link(displayArtist(a.name),detail=albumCount(a.albums.size)){nav.push(ARTIST+a.name)}
                        }
                    }
                }
                album!=null && albumList!=null -> {}
                page==ROOT||page==ALBUMS||page==PLAYED_ALBUMS||artist!=null -> {
                    val albums=if(page==PLAYED_ALBUMS)playedAlbums else artist?.albums?:index.ordered.getValue(order)
                    val reveal=if(page==ALBUMS)Modifier.resultsEntrance(order) else Modifier
                    // Dispose the old grid and its placement animations in the same frame.
                    key(order){
                        LazyVerticalGrid(modifier=reveal,columns=GridCells.Fixed(2),horizontalArrangement=Arrangement.spacedBy(16.dp),
                            contentPadding=bottom){
                            if(page==ROOT)item(key="library/links",contentType="links",span={GridItemSpan(maxLineSpan)}){
                                Column{
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        val ink=colors.onSurface
                                        links.forEach{label->
                                            Box(Modifier.heightIn(min=48.dp).tactile{
                                                nav.push(label)
                                                if(label==LISTS)lists()
                                            },contentAlignment=Alignment.Center){
                                                Text(displayPageName(label),Modifier.background(ink.copy(.07f),capsule)
                                                    .border(1.dp,ink.copy(.16f),capsule).padding(horizontal=12.dp,vertical=8.dp),
                                                    style=MaterialTheme.typography.bodyMedium,color=ink,maxLines=1)
                                            }
                                        }
                                    }
                                    Section(stringResource(R.string.library_added_recently)){nav.push(ALBUMS)}
                                }
                            }
                            if(artist!=null&&albums.isNotEmpty())item(key="section/albums",contentType="section",span={GridItemSpan(maxLineSpan)}){Section(displayPageName(ALBUMS))}
                            if(albums.isEmpty()&&artist==null)item(key="grid/empty",contentType="empty",span={GridItemSpan(maxLineSpan)}){Line(stringResource(R.string.library_no_albums),color=muted)}
                            items(albums,key={it.albumId},contentType={"album"}){record->
                                AlbumTile(record,Modifier.animateItem().fillMaxWidth().padding(bottom=20.dp)){
                                    nav.openCover(record.albumId)
                                }
                            }
                            if(artist!=null){
                                item(key="section/songs",contentType="section",span={GridItemSpan(maxLineSpan)}){Section(displayPageName(SONGS))}
                                itemsIndexed(artist.tracks,key={_,s->s.id},contentType={_,_->"artistSong"},span={_,_->GridItemSpan(maxLineSpan)}){i,s->
                                    SongRow(s,s.id==playing,isPlaying,{Audio.select(artist.tracks,i)},{actions(s)})
                                }
                            }
                        }
                    }
                }
                else -> Line(stringResource(R.string.library_unavailable),color=muted)
            }
            }
        }
    }
}
@Composable private fun albumCount(n:Int)=pluralStringResource(R.plurals.library_album_count,n,n)
private fun duration(ms:Long):String {
    val seconds=ms/1000
    return if(seconds>=3600)String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
    else String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
}

private val sampleRates=android.util.LruCache<String,Int>(512)

@Composable private fun FlacInfo(first:Song){
    val app=LocalContext.current.applicationContext
    val rate by key(first.id){produceState<Int?>(sampleRates.get(first.id),first.id){
        if(value!=null)return@produceState
        value=withContext(Dispatchers.IO){
            sampleRates.get(first.id)?.let{return@withContext it}
            val reader=MediaExtractor()
            val hz=try{
                reader.setDataSource(app,Uri.parse(first.id),null)
                (0 until reader.trackCount).map{reader.getTrackFormat(it)}
                    .firstOrNull{it.containsKey(MediaFormat.KEY_SAMPLE_RATE)}
                    ?.getInteger(MediaFormat.KEY_SAMPLE_RATE)?.takeIf{it>0}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){null}
            finally{reader.release()}
            hz?.also{sampleRates.put(first.id,it)}
        }
    }}
    val hz=rate
    val flacLabel=if(hz!=null)stringResource(R.string.quality_with_rate,"FLAC",hz) else "FLAC"
    Text(flacLabel,color=muted,fontSize=12.sp,
        style=TimeStyle)
}

@Composable private fun AlbumDetail(album:Album,playing:String,isPlaying:Boolean,actions:(Song)->Unit,hazeState:HazeState?,cover:Bitmap?,list:LazyListState,artist:()->Unit){
    val tracks=album.tracks
    val digits=TimeStyle
    val view=LocalView.current
    val context=LocalContext.current
    val isViews=remember(album){isDrakeViewsAlbum(album)}
    var showViewsEgg by remember(album.albumId){mutableStateOf(false)}
    LaunchedEffect(album.albumId,isViews){
        if(isViews && shouldShowViewsEasterEgg(context)){
            markViewsEasterEggShown(context)
            view.tick()
            showViewsEgg=true
        }
    }
    val range=with(LocalDensity.current){224.dp.toPx()}
    val count=pluralStringResource(R.plurals.library_song_count,tracks.size,tracks.size)
    val metadata=remember(album,count){
        listOfNotNull(album.year.takeIf{it>0}?.toString(),count,duration(album.duration)).joinToString(" · ")
    }
    Box(Modifier.fillMaxSize().background(colors.background).clipToBounds()){
        val first=tracks.firstOrNull()?.id
        if(first!=null)AlbumHalo(first,album.albumId,cover,list,Modifier.matchParentSize())
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding().padding(top=72.dp),state=list,contentPadding=bottom){
        item(key="album/header",contentType="albumHeader"){
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                CoverImage(cover,Modifier.widthIn(max=360.dp).fillMaxWidth(.84f).aspectRatio(1f)
                    .then(if(isViews)Modifier.clickable(remember{MutableInteractionSource()},null){view.tick();showViewsEgg=true} else Modifier)
                    .graphicsLayer{
                    val p=if(list.firstVisibleItemIndex>0)1f else (list.firstVisibleItemScrollOffset/range).coerceIn(0f,1f)
                    transformOrigin=TransformOrigin(.5f,0f)
                    translationY=p*20.dp.toPx()
                    alpha=1f-p*.76f
                    scaleX=1f-p*.16f
                    scaleY=scaleX
                },big=true)
                Spacer(Modifier.height(16.dp))
                Text(displayAlbum(album.title),style=MaterialTheme.typography.headlineMedium,textAlign=TextAlign.Center)
                Text(displayArtist(album.artist),Modifier.tactile(artist).padding(vertical=8.dp),
                    style=MaterialTheme.typography.titleMedium,color=accent,textAlign=TextAlign.Center)
                Text(metadata,style=digits,color=muted,fontSize=14.sp)
                if(isViews){
                    Text(stringResource(R.string.views_egg_badge),
                        Modifier.padding(top=4.dp),
                        style=MaterialTheme.typography.labelMedium,color=muted.copy(alpha=.82f),textAlign=TextAlign.Center)
                }
                if(album.flac)FlacInfo(tracks.first())
                Row(Modifier.fillMaxWidth().padding(vertical=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    val playPress=remember{MutableInteractionSource()}
                    val mixPress=remember{MutableInteractionSource()}
                    val buttonShape=remember{RoundedCornerShape(12.dp)}
                    val ink=colors.onSurface
                    Box(Modifier.weight(1f).height(44.dp).glass(hazeState,buttonShape).pressMotion(playPress)
                        .clickable(interactionSource=playPress,indication=null){
                            view.tick();Audio.shuffle(false);Audio.select(tracks,0)
                        },contentAlignment=Alignment.Center){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Icon(RIcons.PlayArrow,null,Modifier.size(20.dp),ink)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.play),style=MaterialTheme.typography.labelLarge,color=ink,maxLines=1)
                        }
                    }
                    Box(Modifier.weight(1f).height(44.dp).glass(hazeState,buttonShape).pressMotion(mixPress)
                        .clickable(interactionSource=mixPress,indication=null){
                            view.tick();Audio.shuffle(true);Audio.select(tracks,Random.nextInt(tracks.size))
                        },contentAlignment=Alignment.Center){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Icon(RIcons.Shuffle,null,Modifier.size(20.dp),ink)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.shuffle),style=MaterialTheme.typography.labelLarge,color=ink,maxLines=1)
                        }
                    }
                }
                Hairline()
            }
        }
        var offset=0
        album.discs.forEach{(disc,group)->
            val start=offset
            if(album.discs.size>1)item(key="disc/$disc",contentType="disc"){Box(Modifier.padding(horizontal=16.dp)){Section(stringResource(R.string.disc_number,disc))}}
            itemsIndexed(group,key={_,s->s.id},contentType={_,_->"track"}){i,s->
                Row(Modifier.animateItem().fillMaxWidth().songPress({Audio.select(tracks,start+i)},{actions(s)}).padding(horizontal=16.dp).heightIn(min=56.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    Text(if(s.trackNum>0)s.trackNum.toString() else "–",Modifier.width(36.dp),
                        style=digits,fontSize=14.sp,color=muted)
                    Column(Modifier.weight(1f).padding(end=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Line(displayTitle(s.title),16,s.id==playing,if(s.id==playing)accent else colors.onSurface)
                        if(s.artist!=album.artist)Line(displayArtist(s.artist),14,color=colors.secondary)
                    }
                    if(s.id==playing){LiveAudioSignal(color=accent,isPlaying=isPlaying);Spacer(Modifier.width(12.dp))}
                    Text(remember(s.duration){duration(s.duration)},style=digits,color=muted)
                    Btn(RIcons.More,stringResource(R.string.song_actions),20,muted){actions(s)}
                }
                Box(Modifier.padding(start=52.dp,end=16.dp)){Hairline()}
            }
            offset+=group.size
        }
    }
    if(showViewsEgg)ViewsEasterEggDialog{showViewsEgg=false}
    }
}
