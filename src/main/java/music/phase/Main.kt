package music.phase
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.chrisbanes.haze.*

import androidx.lifecycle.repeatOnLifecycle
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.*
import android.util.*
import androidx.activity.*
import androidx.core.view.WindowCompat
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.platform.LocalView

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.text.Collator
import kotlin.math.roundToInt

private const val HISTORY="Historial"
private const val STATS="\u0000stats"
private val songOrderKey=stringPreferencesKey("song_order")
private val albumOrderKey=stringPreferencesKey("album_order")
private val favoriteLock=Mutex()

class Main:ComponentActivity(){
    private val animationScale=PhaseMotion()
    override fun onResume(){
        super.onResume()
        animationScale.system=android.provider.Settings.Global.getFloat(contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)
    }
    private var release:()->Unit={}
    override fun onStart(){
        super.onStart()
        val f=MediaController.Builder(this,SessionToken(this,ComponentName(this,Playback::class.java))).buildAsync()
        release={MediaController.releaseFuture(f)}
    }
    override fun onStop(){release();super.onStop()}
    override fun onTrimMemory(level:Int){
        super.onTrimMemory(level)
        if(level>=ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN){
            // Composed images may still hold references, so never recycle cached bitmaps here.
            largeCovers.evictAll()
            thumbs.trimToSize(thumbs.maxSize()/2)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        val initialTheme=readLaunchTheme(this)
        setTheme(launchThemeStyle(initialTheme))
        super.onCreate(savedInstanceState)
        val initialLocaleFade=consumePendingLocaleFade(this)
        val transparent=SystemBarStyle.auto(0,0)
        enableEdgeToEdge(transparent,transparent)
        window.isStatusBarContrastEnforced=false
        window.isNavigationBarContrastEnforced=false
        val bars=WindowCompat.getInsetsController(window,window.decorView)
        Store.open(this)
        ListeningStats.open(this)
        window.setBackgroundDrawableResource(launchThemeColor(initialTheme))
        if(Build.VERSION.SDK_INT>=31)finishPulse()
        val parent=window.decorView.createLifecycleAwareWindowRecomposer(animationScale,lifecycle)
        setContent(parent=parent) {
            val loaded=preferences.data.collectAsStateWithLifecycle(initialValue=null).value
            val settings=loaded?:emptyPreferences()
            val theme=settings[themeKey]?:initialTheme
            val dark=theme>=2 || theme==0 && isSystemInDarkTheme()
            val bg=when{theme==3->Color.Black;dark->Color(0xff19191b);else->Color.White}
            val fg=if(dark)Color.White else Color(0xff101012)
            val soft=if(dark)Color(0xff303033) else Color(0xffe6e6ea)
            LaunchedEffect(loaded,theme){
                if(loaded!=null)syncLaunchTheme(this@Main,theme)
            }
            DisposableEffect(dark){
                bars.isAppearanceLightStatusBars=!dark
                bars.isAppearanceLightNavigationBars=!dark
                onDispose{}
            }
            val primary=accentColor(settings[accentKey]?:0,dark)
            val animateLaunch=settings[launchKey]!=false && (settings[motionKey]?:0)!=2 &&
                savedInstanceState==null
            if(loaded!=null)SideEffect{animationScale.mode=settings[motionKey]?:0}
            val windowBackground=remember(bg){android.graphics.drawable.ColorDrawable(bg.toArgb())}
            LaunchedEffect(loaded,bg){if(loaded!=null)window.setBackgroundDrawable(windowBackground)}
            val palette=(if(dark)darkColorScheme() else lightColorScheme()).copy(
                background=bg,surface=bg,onSurface=fg,onBackground=fg,primary=primary,onPrimary=bg,
                secondary=if(dark)Color(0xFFD0D0D5) else Color(0xFF39393E),
                surfaceVariant=soft,secondaryContainer=soft,onSecondaryContainer=fg,
                outlineVariant=fg.copy(if(dark).14f else .20f),
                onSurfaceVariant=if(dark)Color(0xFFB2B2BA) else Color(0xFF58585E),
                surfaceContainerHigh=soft,surfaceTint=fg)
            val scope=rememberCoroutineScope()
            var localeFadeAlpha by remember{mutableFloatStateOf(if(initialLocaleFade)1f else 0f)}
            var localeFadeVisible by remember{mutableStateOf(initialLocaleFade)}
            LaunchedEffect(Unit){
                if(initialLocaleFade){
                    localeFadeAlpha=1f
                    animate(1f,0f,animationSpec=tween(220,easing=FastOutSlowInEasing)){value,_->
                        localeFadeAlpha=value
                    }
                    localeFadeVisible=false
                }
            }
            val runLocaleFadeOut:(()->Unit)->Unit=remember(scope){
                {onDone->
                    scope.launch{
                        kotlinx.coroutines.delay(90L)
                        localeFadeVisible=true
                        animate(localeFadeAlpha,1f,animationSpec=tween(140,easing=FastOutSlowInEasing)){value,_->
                            localeFadeAlpha=value
                        }
                        onDone()
                    }
                }
            }
            MaterialTheme(colorScheme=palette,typography=PhaseType){
                CompositionLocalProvider(LocalOptions provides settings,LocalLocaleFadeOut provides runLocaleFadeOut){
                    Feedback(settings[hapticKey]!=false){
                        Surface(Modifier.fillMaxSize(),color=if(loaded!=null)bg else Color.Transparent){
                            Box(Modifier.fillMaxSize()){
                                if(loaded!=null){
                                    LaunchReveal(animateLaunch,bg,fg){App(settings)}
                                }
                                if(localeFadeVisible){
                                    Box(Modifier.fillMaxSize().zIndex(1000f).graphicsLayer{alpha=localeFadeAlpha}.background(bg))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

val colors @Composable get()=MaterialTheme.colorScheme
val muted @Composable get()=colors.onSurfaceVariant
val capsule=RoundedCornerShape(50)
private val missing=LruCache<String,Boolean>(1500)
@OptIn(ExperimentalCoroutinesApi::class)
private val artworkIO=Dispatchers.IO.limitedParallelism(2)
private const val MiB=1024*1024
private fun bitmapCache(bytes:Int)=object:LruCache<String,Bitmap>(bytes){
    override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
}
private val thumbs=bitmapCache((Runtime.getRuntime().maxMemory()/8).coerceIn(16L*MiB,48L*MiB).toInt())
private val largeCovers=bitmapCache(8*MiB)
internal fun cachedThumbnail(id:String)=thumbs.get("$id/168")?:thumbs.get("$id/448")

@Composable internal fun coverBitmap(id:String,px:Int):Bitmap?=key(id,px){
    val app=LocalContext.current.applicationContext
    val key="$id/$px"
    val cache=if(px>=960)largeCovers else thumbs
    val initial=remember(key){cache.get(key)}
    val bitmap by produceState(initial,key){
        if(initial!=null || id.isBlank() || missing.get(id)==true)return@produceState
        value=withContext(artworkIO){
            cache.get(key)?.let{return@withContext it}
            suspendCancellableCoroutine<Bitmap?>{result->
                val signal=CancellationSignal()
                result.invokeOnCancellation{signal.cancel()}
                val loaded=try{
                    app.contentResolver.loadThumbnail(Uri.parse(id),Size(px,px),signal)
                }catch(e:java.io.FileNotFoundException){
                    if(result.isActive)missing.put(id,true)
                    null
                }catch(e:Exception){
                    if(e is CancellationException)throw e
                    null
                }
                if(result.isActive){
                    if(loaded!=null)cache.put(key,loaded)
                    result.resumeWith(Result.success(loaded))
                }
            }
        }
    }
    bitmap
}
@Composable fun Art(id:String,modifier:Modifier,px:Int=168){
    CoverImage(coverBitmap(id,px),modifier)
}
@Composable internal fun CoverImage(bitmap:Bitmap?,modifier:Modifier,big:Boolean=false){
    val shape=RoundedCornerShape(if(big)12.dp else 10.dp)
    val image=remember(bitmap){bitmap?.asImageBitmap()}
    if(image!=null){
        Image(image,null,modifier.clip(shape),contentScale=ContentScale.Crop)
    }else{
        val ink=colors.onSurfaceVariant.copy(alpha=.74f)
        Box(modifier.clip(shape).background(colors.surfaceVariant.copy(alpha=.55f))
            .border(1.dp,colors.outlineVariant,shape),Alignment.Center){
            Icon(RIcons.DoubleNote,null,Modifier.layout{ measurable,constraints->
                val bounded=constraints.hasBoundedWidth && constraints.hasBoundedHeight
                val side=if(bounded){
                    val base=minOf(constraints.maxWidth,constraints.maxHeight)
                    (base*.34f).roundToInt().coerceIn(18.dp.roundToPx(),120.dp.roundToPx())
                }else{
                    (if(big)96.dp else 20.dp).roundToPx()
                }
                val placeable=measurable.measure(Constraints.fixed(side,side))
                layout(side,side){placeable.place(0,0)}
            },ink)
        }
    }
}
@Composable fun Btn(icon:ImageVector,desc:String,size:Int=24,tint:Color=colors.onSurface,click:()->Unit){
    val press=remember{MutableInteractionSource()}
    val view=LocalView.current
    IconButton(onClick={view.tick();click()},interactionSource=press,
        modifier=Modifier.size(maxOf(48,size+12).dp).pressMotion(press)){
        Icon(icon,desc,Modifier.size(size.dp),tint)
    }
}
@Composable internal fun SmallIcon(icon:ImageVector,desc:String,dpSize:Int=22,action:()->Unit){
    Box(Modifier.size(40.dp).clip(CircleShape).tactile(action),contentAlignment=Alignment.Center){
        Icon(icon,desc,Modifier.size(dpSize.dp))
    }
}
@Composable fun Line(text:String,size:Int=16,bold:Boolean=false,color:Color=colors.onSurface,modifier:Modifier=Modifier){
    val type=MaterialTheme.typography
    val style=when{
        size>=30->type.headlineLarge
        size>=24->type.headlineMedium
        size>=20->type.titleLarge
        size>=16->if(bold)type.titleMedium else type.bodyLarge
        size>=14->if(bold)type.titleSmall else type.bodyMedium
        else->type.bodySmall
    }
    Text(text,modifier=modifier,style=style,fontSize=size.sp,fontWeight=if(bold)style.fontWeight else FontWeight.Normal,
        color=color,maxLines=1,overflow=TextOverflow.Ellipsis)
}
@Composable fun Field(value:String,hint:String,change:(String)->Unit){
    val search=rememberTextFieldState(value)
    val latest by rememberUpdatedState(change)
    LaunchedEffect(search){snapshotFlow{search.text.toString()}.collect{latest(it)}}
    Row(Modifier.fillMaxWidth().clip(capsule).background(colors.surfaceVariant).padding(horizontal=16.dp).height(48.dp),
        verticalAlignment=Alignment.CenterVertically){
        Icon(RIcons.Search,null,tint=muted)
        Spacer(Modifier.width(12.dp))
        BasicTextField(state=search,modifier=Modifier.weight(1f),lineLimits=TextFieldLineLimits.SingleLine,cursorBrush=SolidColor(colors.primary),
            textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface),
            decorator={if(search.text.isEmpty())Line(hint,16,color=muted);it()})
        if(search.text.isNotEmpty())Btn(RIcons.Close,stringResource(R.string.clear_search),20){search.clearText()}
    }
}
internal fun <T> tabSpring()=spring<T>(dampingRatio=1f,stiffness=335f)

private data class Screen(val tab:Int,val page:String,val depth:Int,val playlist:String?,val dockChange:Int){
    // A detail always stays above its parent, even if a push reverses before settling.
    val layer get()=depth*2 + if(playlist!=null)1 else 0
    fun pushes(next:Screen)=next.layer>layer
}
private fun <T> stackSpring()=spring<T>(dampingRatio=.96f,stiffness=360f)

private enum class SongOrder(@StringRes val labelRes:Int){
    Title(R.string.song_order_title),Recent(R.string.song_order_recent),
    Artist(R.string.album_order_artist),Duration(R.string.metadata_duration);

    fun sorted(songs:List<Song>):List<Song>{
        val collator=Collator.getInstance().apply{strength=Collator.SECONDARY}
        val title=compareBy<Song,String>(collator){it.title}
        val order=when(this){
            Title->title
            Recent->compareByDescending<Song>{it.dateAdded}.then(title)
            Artist->compareBy<Song,String>(collator){it.artist}.then(title)
            Duration->compareBy<Song>{it.duration}.then(title)
        }
        return songs.sortedWith(order)
    }
}

// Keep the scroll key paired with the rows actually delivered by the background job.
private data class SongResults(val order:SongOrder,val filter:String,val rows:List<Song>)

@Composable internal fun PhaseDropdownMenu(expanded:Boolean,onDismiss:()->Unit,minWidth:Dp=224.dp,maxWidth:Dp=320.dp,
    content:@Composable ColumnScope.()->Unit){
    val dark=colors.background.luminance()<.5f
    val shape=RoundedCornerShape(22.dp)
    // Opaque on purpose: a translucent popup lets the settings underneath bleed through.
    val surface=if(dark) Color(0xFF202024) else Color.White
    val rim=if(dark) Color.White.copy(alpha=.16f) else colors.onSurface.copy(alpha=.10f)
    DropdownMenu(expanded,onDismiss,modifier=Modifier.widthIn(min=minWidth,max=maxWidth),
        shape=shape,containerColor=surface,tonalElevation=0.dp,shadowElevation=12.dp,
        border=BorderStroke(1.dp,rim)){
        Column(Modifier.padding(vertical=6.dp),content=content)
    }
}

@Composable internal fun PhaseMenuItem(label:String,icon:ImageVector?=null,selected:Boolean=false,onClick:()->Unit){
    val leading=if(selected)RIcons.Check else icon
    val shape=RoundedCornerShape(16.dp)
    DropdownMenuItem(
        text={Text(label,style=MaterialTheme.typography.bodyLarge,
            fontWeight=if(selected)FontWeight.Medium else FontWeight.Normal,
            color=if(selected)colors.primary else colors.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)},
        onClick=onClick,
        modifier=Modifier.padding(horizontal=6.dp).heightIn(min=48.dp).clip(shape)
            .background(if(selected)colors.primary.copy(alpha=.12f) else Color.Transparent,shape),
        leadingIcon={
            Box(Modifier.size(24.dp),contentAlignment=Alignment.Center){
                if(leading!=null)Icon(leading,null,Modifier.size(20.dp),
                    if(selected)colors.primary else muted)
            }
        },
        contentPadding=PaddingValues(start=12.dp,end=14.dp))
}

@Composable internal fun PhaseMenuDivider(inset:Dp=12.dp){
    HorizontalDivider(Modifier.padding(horizontal=inset,vertical=4.dp),
        thickness=.5.dp,color=colors.outlineVariant.copy(alpha=.6f))
}

@Composable private fun SongSort(order:SongOrder,change:(SongOrder)->Unit){
    var menu by remember{mutableStateOf(false)}
    Box{
        TextButton({menu=true}){
            Icon(sortIcon,null,Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(order.labelRes))
        }
        PhaseDropdownMenu(menu,{menu=false},minWidth=228.dp){
            SongOrder.entries.forEach{option->
                PhaseMenuItem(stringResource(option.labelRes),selected=order==option){
                    change(option);menu=false
                }
            }
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable fun App(settings:Preferences){
    val hazeState=rememberHazeState()
    val ctx=LocalContext.current
    val permission=if(Build.VERSION.SDK_INT>=33)"android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
    var granted by remember{mutableStateOf(ctx.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED)}
    var revision by remember{mutableIntStateOf(0)}
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted=it}
    var library by remember{mutableStateOf(LibraryIndex(emptyList()))}
    val songs=library.songs
    val nav=rememberLibraryNavigation()
    var loading by remember{mutableStateOf(true)}
    var failed by remember{mutableStateOf(false)}
    LaunchedEffect(Unit){if(!granted)request.launch(permission)}
    LaunchedEffect(granted,revision){
        if(granted){
            loading=true
            try{
                Store.ready.await()
                val raw=scan(ctx)
                Store.dao.edits().collectLatest{edits->
                    val previous=library
                    library=withContext(Dispatchers.Default){
                        if(previous.originals===raw)previous.withEdits(edits) else LibraryIndex(raw,edits)
                    }
                    failed=false
                    loading=false
                }
            }
            catch(e:SecurityException){granted=false}
            catch(e:Exception){if(e is CancellationException)throw e;failed=true}
            loading=false
        }
    }
    val savedLists by remember{Store.dao.lists()}.collectAsStateWithLifecycle(emptyList())
    val favorites=remember(savedLists){savedLists.firstOrNull{it.name.equals("Favoritas",true)}?:Shelf("Favoritas","")}
    val lists=remember(savedLists){listOf(favorites)+savedLists.filterNot{it==favorites}}
    val history by remember{Store.dao.history()}.collectAsStateWithLifecycle(emptyList())
    val now by Audio.now.collectAsStateWithLifecycle()
    val stats by ListeningStats.data.collectAsStateWithLifecycle()
    val statsMinutes=stats.totalMs/60_000L
    var dockChange by remember{mutableIntStateOf(0)}
    var tab by rememberSaveable{mutableIntStateOf(1)}
    var selected by rememberSaveable{mutableStateOf<String?>(null)}
    val shelf=remember(lists,selected){lists.find{it.name==selected}}
    val songOrder=remember(settings[songOrderKey]){SongOrder.entries.find{it.name==settings[songOrderKey]}?:SongOrder.Title}
    val albumOrder=remember(settings[albumOrderKey]){AlbumOrder.entries.find{it.name==settings[albumOrderKey]}?:AlbumOrder.Recent}
    fun saveOrder(key:Preferences.Key<String>,order:Enum<*>){
        val preferences=ctx.applicationContext.preferences
        Store.jobs.launch(start=CoroutineStart.UNDISPATCHED){preferences.edit{it[key]=order.name}}
    }
    fun toggleFavorite(song:Song){
        val id=song.id
        Store.jobs.launch{
            favoriteLock.withLock{
                val current=Store.dao.lists().first().firstOrNull{it.name.equals("Favoritas",true)}
                    ?:Shelf("Favoritas","")
                val ids=current.ids()
                Store.dao.save(current.with(if(id in ids)ids-id else ids+id))
            }
        }
    }
    val sortedSongs by produceState(SongResults(songOrder,"",songs),songs,songOrder){
        val order=songOrder
        value=withContext(Dispatchers.Default){SongResults(order,"",order.sorted(songs))}
    }
    var query by rememberSaveable{mutableStateOf("")}
    var dialog by remember{mutableStateOf("")}
    var pending by remember{mutableStateOf<Song?>(null)}
    var expanded by rememberSaveable{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val motion=remember{PlayerMotion(scope,expanded){expanded=it}}
    // Keep the sheet mounted until it is completely off-screen; removing it earlier
    // pops the last visible strip off the display.
    val showFull by remember(motion){derivedStateOf{motion.target||motion.fraction>0f}}
    var returnTab by rememberSaveable{mutableStateOf<Int?>(null)}
    fun openLibrary(route:String){
        if(tab!=1)returnTab=tab
        tab=1
        nav.push(route)
    }
    LaunchedEffect(now.id){if(now.id.isBlank()&&motion.target)motion.to(false)}
    val tabs=remember{listOf("Inicio","Biblioteca","Listas")}
    val icons=remember{listOf(RIcons.Home,RIcons.LibraryMusic,RIcons.QueueMusic)}
    // Keep playback feedback independent of the Room history write.
    var recent by remember{mutableStateOf(emptyList<String>())}
    val homeList=rememberLazyListState()
    // Media3 takes over the highlight as soon as the playing ID changes.
    var requested by remember(now.id,now.error){mutableStateOf<String?>(null)}
    var recentTap by remember{mutableIntStateOf(0)}
    var touchingRecent by remember{mutableStateOf(false)}
    LaunchedEffect(tab,history,now.id,requested,touchingRecent,recentTap){
        val next=history.distinct()
        if(tab!=0 || touchingRecent || recent==next)return@LaunchedEffect
        if(recent.isNotEmpty()){
            if(requested!=null)return@LaunchedEffect
            delay(800)
        }
        recent=next
    }
    val byId by produceState<Map<String,Song>>(emptyMap(),songs){
        val snapshot=songs
        value=withContext(Dispatchers.Default){snapshot.associateBy{it.id}}
    }
    val playedAlbums=remember(history,byId,library){
        history.mapNotNull{uri->byId[uri]?.let{library.albums[it.albumKey]}?.takeIf{it.visible}}
            .distinctBy{it.albumId}
    }
    val albumPreview=remember(playedAlbums){playedAlbums.take(12)}
    LaunchedEffect(byId,library.overrides){Audio.syncCatalog(byId,library.overrides.keys)}
    fun back(){
        when{
            showFull->motion.to(false)
            tab==0 && nav.page==HISTORY->nav.pop()
            tab==1 && returnTab!=null->{
                nav.pop()
                if(nav.page=="Biblioteca"||nav.page=="Listas"||nav.page==HISTORY){
                    tab=returnTab?:1
                    returnTab=null
                }
            }
            selected!=null->selected=null
            else->{nav.pop();tab=1;query=""}
        }
    }
    BackHandler(showFull||selected!=null||nav.canPop){back()}
    Box(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))){
        val songScreen:@Composable (Screen)->Unit={screen->
            val tab=screen.tab
            val recentList=tab==2 && screen.playlist==""
            val inHistory=tab==0 && screen.page==HISTORY
            val home=tab==0 && !inHistory
            val historyState=if(inHistory)rememberLazyListState() else null
            var displayed by remember{mutableStateOf(recent)}
            var lifting by remember{mutableStateOf<String?>(null)}
            // Keep the reading position stable while the latest play is above the viewport.
            val orderIds=if(historyState!=null){
                LaunchedEffect(recent,touchingRecent,lifting){
                    if(lifting!=null || displayed==recent || touchingRecent)return@LaunchedEffect
                    snapshotFlow{!historyState.canScrollBackward && !historyState.isScrollInProgress}.first{it}
                    historyState.requestScrollToItem(0)
                    displayed=recent
                }
                displayed
            }else recent
            val shelf=remember(lists,screen.playlist){lists.find{it.name==screen.playlist}}
            val extraLists=remember(lists){lists.drop(1)}
            val results=if(tab==1 && query.isNotBlank()){
                val filter=query.trim().lowercase(Locale.ROOT)
                val ordered=sortedSongs
                produceState(ordered,ordered,filter){
                    value=withContext(Dispatchers.Default){
                        SongResults(ordered.order,filter,ordered.rows.filter{filter in it.key})
                    }
                }.value
            }else sortedSongs
            val recentSongs=remember(history,byId,tab){
                if(tab==2)history.distinct().mapNotNull{byId[it]} else emptyList()
            }
            val shown=if(recentList)recentSongs else when(tab){
                0->remember(orderIds,byId,home){
                    val available=orderIds.mapNotNull{byId[it]}
                    if(home)available.take(5) else available
                }
                1->results.rows
                else->produceState<List<Song>>(emptyList(),shelf,byId){
                    val lookup=byId
                    value=withContext(Dispatchers.Default){shelf?.ids().orEmpty().mapNotNull{lookup[it]}}
                }.value
            }
            val folders=tab==2&&screen.playlist==null
            Column(Modifier.fillMaxSize().padding(horizontal=16.dp)){
                Row(Modifier.fillMaxWidth().height(72.dp),verticalAlignment=Alignment.CenterVertically){
                    if(recentList||shelf!=null||tab==1||screen.depth>1)HeaderBack({back()},hazeState)
                    Box(Modifier.weight(1f)){
                        val title=when{
                            recentList->stringResource(R.string.album_order_recent)
                            shelf!=null->displayShelfName(shelf.name)
                            inHistory->displayPageName(HISTORY)
                            tab==1->displayPageName("Canciones")
                            else->displayPageName(tabs[tab])
                        }
                        if(inHistory && granted && !loading && !failed){
                            Column{
                                Line(title,26,true)
                                Text(pluralStringResource(R.plurals.library_song_count,shown.size,shown.size),
                                    style=TimeStyle,color=muted)
                            }
                        }else Line(title,if(shelf!=null||tab==1||inHistory)26 else 32,true)
                    }
                    if(shelf!=null && tab==2){
                        Spacer(Modifier.width(8.dp))
                        HeaderAction(RIcons.Add,stringResource(R.string.add_songs),hazeState){pending=null;dialog="edit"}
                    }
                    Spacer(Modifier.width(8.dp))
                    HeaderAction(RIcons.Settings,stringResource(R.string.settings),hazeState){dialog="settings"}
                }
                if(tab==1)Field(query,stringResource(R.string.search_song_or_artist)){query=it}
                if(!folders && (tab!=0 || !granted || loading || failed))Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){
                        Line(when{
                            !granted->stringResource(R.string.audio_permission)
                            loading->stringResource(R.string.library_loading)
                            failed->stringResource(R.string.library_read_error)
                            else->pluralStringResource(R.plurals.library_song_count,shown.size,shown.size)
                        },15,tab==0,muted)
                    }
                    if(tab==1)SongSort(songOrder){saveOrder(songOrderKey,it)}
                    if(tab==1)Btn(RIcons.Refresh,stringResource(R.string.refresh_library)){if(granted){missing.evictAll();revision++} else request.launch(permission)}
                }
                val rows=shown
                val lift=if(historyState!=null && lifting!=null)remember(lifting){Animatable(0f)} else null
                val origin=if(lift!=null)rows.indexOfFirst{it.id==lifting} else -1
                // Only travel to the first slot or just beyond the viewport on long lists.
                val distance=remember(lift){if(historyState==null)0 else
                    minOf(origin,origin-historyState.firstVisibleItemIndex+1).coerceAtLeast(0)}
                if(historyState!=null && lift!=null){
                    LaunchedEffect(lift){
                        if(origin>0)lift.animateTo(1f,tween(360,easing=FastOutSlowInEasing))
                        snapshotFlow{!historyState.isScrollInProgress}.first{it}
                        historyState.requestScrollToItem(historyState.firstVisibleItemIndex,
                            historyState.firstVisibleItemScrollOffset)
                        if(origin>0)displayed=listOf(rows[origin].id)+(displayed-rows[origin].id)
                        lifting=null
                    }
                }
                val songRow:@Composable (Int,Song)->Unit={i,s->
                    val active=s.id==(requested?:now.id)
                    SongRow(s,active,if(active)now.running else false,{
                        if(tab==0)recentTap++
                        requested=s.id.takeIf{it!=now.id && Audio.engine!=null}
                        Audio.select(rows,i)
                        if(tab==0 && Audio.engine!=null){
                            recent=listOf(s.id)+(recent-s.id)
                            if(inHistory)lifting=s.id
                        }
                    }){
                        pending=s;dialog="actions"
                    }
                }
                val order=if(tab==1)results.order else null
                val filter=if(tab==1)results.filter else null
                val entrance=if(tab==1)Modifier.resultsEntrance(results.order,results.filter) else Modifier
                // Dispose outgoing placement animations before displaying the new first row.
                key(tab,screen.playlist,order,filter,inHistory){
                    val touchGuard=if(tab!=0)Modifier else Modifier.pointerInput(Unit){
                        try{
                            awaitEachGesture{
                                awaitFirstDown(requireUnconsumed=false)
                                touchingRecent=true
                                do{val event=awaitPointerEvent()}while(event.changes.any{it.pressed})
                                touchingRecent=false
                            }
                        }finally{touchingRecent=false}
                    }
                    if(folders)LazyVerticalGrid(GridCells.Fixed(2),Modifier.fillMaxSize(),
                        contentPadding=PaddingValues(top=16.dp,bottom=184.dp),
                        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(24.dp)){
                        item("favorites",contentType="folderTile"){
                            ListTile(displayShelfName(favorites.name),remember(favorites){favorites.ids().size},Color(0xB060203C),
                                {selected=favorites.name}){
                                Canvas(Modifier.size(64.dp)){
                                    scale(size.width/24f,size.height/24f,androidx.compose.ui.geometry.Offset.Zero){
                                        drawPath(Path().apply{
                                            moveTo(12f,21f)
                                            cubicTo(9f,18f,2f,13f,2f,8f)
                                            cubicTo(2f,2f,9f,1f,12f,6f)
                                            cubicTo(15f,1f,22f,2f,22f,8f)
                                            cubicTo(22f,13f,15f,18f,12f,21f)
                                            close()
                                        },Color(0xFFFFB3CD),style=Stroke(1.6f))
                                    }
                                }
                            }
                        }
                        item("recent",contentType="folderTile"){
                            ListTile(stringResource(R.string.album_order_recent),recentSongs.size,Color(0xB034296A),{selected=""}){
                                Canvas(Modifier.size(64.dp)){
                                    val tint=Color(0xFFCEC3FF)
                                    drawCircle(tint,size.width*.42f,style=Stroke(4.dp.toPx()))
                                    drawLine(tint,center,center.copy(y=size.height*.26f),4.dp.toPx(),StrokeCap.Round)
                                    drawLine(tint,center,center.copy(x=size.width*.68f,y=size.height*.61f),4.dp.toPx(),StrokeCap.Round)
                                }
                            }
                        }
                        item("new",contentType="folderTile"){
                            ListTile(stringResource(R.string.new_list),null,Color(0xAD29292F),{pending=null;dialog="new"}){
                                Canvas(Modifier.size(48.dp)){
                                    drawLine(Color.White,center.copy(x=0f),center.copy(x=size.width),3.dp.toPx(),StrokeCap.Round)
                                    drawLine(Color.White,center.copy(y=0f),center.copy(y=size.height),3.dp.toPx(),StrokeCap.Round)
                                }
                            }
                        }
                        item("stats",contentType="folderTile"){
                            ListTile(stringResource(R.string.stats_title),null,Color(0xB00E4F43),{selected=STATS},detail=stringResource(R.string.timer_minutes,statsMinutes)){
                                Icon(RIcons.BarChart,null,Modifier.size(64.dp),Color.White)
                            }
                        }
                        items(extraLists,key={"list/"+it.name},contentType={"folderTile"}){s->
                            ListTile(s.name,remember(s){s.ids().size},Color(0xA6373948),{selected=s.name}){
                                Icon(RIcons.QueueMusic,null,Modifier.size(64.dp),Color.White)
                                Box(Modifier.align(Alignment.TopEnd)){
                                    Btn(RIcons.DeleteOutline,stringResource(R.string.delete_list)){selected=s.name;dialog="delete"}
                                }
                            }
                        }
                    }else LazyColumn(Modifier.fillMaxSize().then(touchGuard).then(entrance),
                        state=if(home)homeList else historyState?:rememberLazyListState(),
                        contentPadding=PaddingValues(bottom=174.dp)){
                        if(home)item(key="home/recent",contentType="recent"){
                            Column(Modifier.fillMaxWidth()){
                                if(granted&&!loading&&!failed){
                                    Box(Modifier.fillMaxWidth().heightIn(min=56.dp),contentAlignment=Alignment.CenterStart){
                                        Section(stringResource(R.string.heard_recently),compact=true){nav.push(HISTORY)}
                                    }
                                }
                                RecentRows(rows,songRow)
                            }
                        }else itemsIndexed(rows,key={_,song->song.id},contentType={_,_->"song"}){i,s->
                            if(inHistory){
                                val move=if(lift==null || i>origin)Modifier else Modifier
                                    .zIndex(if(i==origin)1f else 0f).graphicsLayer{
                                        val progress=lift.value
                                        translationY=size.height*progress*(if(i==origin)-distance else 1)
                                        if(i!=origin)alpha=kotlin.math.abs(i+progress-origin+distance*progress).coerceIn(0f,1f)
                                    }
                                Box(move){songRow(i,s)}
                            }else Box(Modifier.animateItem(placementSpec=spring(.95f,290f))){songRow(i,s)}
                        }
                        if(rows.isEmpty()&&(!loading||!granted))item(key=-1,contentType="empty"){
                            Column(Modifier.fillMaxWidth().padding(top=24.dp),horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.Center){
                                Icon(icons[tab],null,Modifier.size(48.dp),muted)
                                Spacer(Modifier.height(16.dp))
                                Text(when{
                                    recentList && granted->stringResource(R.string.empty_recent)
                                    !granted->stringResource(R.string.empty_permission)
                                    tab==0->stringResource(R.string.empty_recent)
                                    tab==2->stringResource(R.string.empty_list)
                                    query.isNotEmpty()->stringResource(R.string.no_results)
                                    else->stringResource(R.string.empty_library)
                                },color=muted)
                                if(!granted)TextButton({request.launch(permission)}){Text(stringResource(R.string.grant_access))}
                            }
                        }
                        if(home&&granted&&playedAlbums.isNotEmpty()){
                            item(key="home/albums",contentType="albumStrip"){
                                Section(displayPageName(PLAYED_ALBUMS)){openLibrary(PLAYED_ALBUMS)}
                                val strip=rememberLazyListState()
                                LaunchedEffect(playedAlbums.firstOrNull()?.albumId){
                                    withFrameNanos{}
                                    snapshotFlow{!strip.isScrollInProgress}.first{it}
                                    strip.animateScrollToItem(0)
                                }
                                LazyRow(state=strip,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                    items(albumPreview,key={it.albumId},contentType={"album"}){a->
                                        AlbumTile(a,Modifier.width(156.dp)){nav.openCover(a.albumId,fromHome=true,open=::openLibrary)}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val route=Screen(tab,nav.page,nav.depth,if(tab==2)selected else null,dockChange)
        val navigation=updateTransition(route,label="Navegación")
        val page=navigation.animateFloat(transitionSpec={tabSpring()},label="Posición de pestaña"){it.tab.toFloat()}
        LaunchedEffect(navigation){
            snapshotFlow{!navigation.isRunning && navigation.currentState==navigation.targetState}
                .collectLatest{idle->
                    if(idle){
                        // Wait for the outgoing SaveableStateProvider to leave composition.
                        withFrameNanos{}
                        if(!navigation.isRunning && navigation.currentState==navigation.targetState)
                            nav.discardRetired()
                    }
                }
        }
        Box(Modifier.fillMaxSize().clipToBounds().hazeSource(hazeState)){
            navigation.AnimatedContent(Modifier.fillMaxSize().background(colors.background),
                contentKey={Triple(it.tab,it.page,it.playlist)},transitionSpec={
                    val stack=this.initialState.dockChange==this.targetState.dockChange
                    if(stack){
                        val push=initialState.pushes(targetState)
                        val enter=slideInHorizontally(stackSpring()){if(push)it else -(it*.26f).toInt()}
                        val exit=slideOutHorizontally(stackSpring()){if(push)-(it*.26f).toInt() else it}
                        (enter togetherWith exit).apply{
                            targetContentZIndex=targetState.layer.toFloat()
                        }.using(null)
                    }else{
                        val direction=if(targetState.tab>initialState.tab)1 else -1
                        val enter=slideInHorizontally(tabSpring()){it*direction}
                        val exit=slideOutHorizontally(tabSpring()){-it*direction}
                        (enter togetherWith exit).apply{
                            targetContentZIndex=targetState.layer.toFloat()
                        }.using(null)
                    }
                }){screen->
                val veil=transition.animateFloat(transitionSpec={stackSpring()},label="Velo"){state->
                    val above=when(state){
                        EnterExitState.PreEnter->navigation.currentState
                        EnterExitState.PostExit->navigation.targetState
                        EnterExitState.Visible->null
                    }
                    if(above!=null && above.dockChange==screen.dockChange && screen.pushes(above)) .32f else 0f
                }
                Box(Modifier.fillMaxSize().background(colors.background).drawWithContent{
                    drawContent()
                    if(veil.value>0f)drawRect(Color.Black,alpha=veil.value)
                }){
                    val albumPage=screen.tab==1 && screen.page.startsWith("album/")
                    Box(Modifier.fillMaxSize()
                        .then(if(screen.tab==2 && screen.playlist==STATS || albumPage) Modifier else Modifier.statusBarsPadding())
                        .then(if(albumPage) Modifier else Modifier.displayCutoutPadding())
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))){
                        CompositionLocalProvider(LocalBarsCovered provides (showFull || dialog.isNotEmpty())){
                            if(screen.tab==2 && screen.playlist==STATS){
                                ListeningStatsScreen(byId,hazeState){back()}
                            }else if(screen.tab==1 && screen.page!="Canciones" && screen.page!="Listas"){
                                LibraryScreens(library,nav,now.id,now.running,granted,loading,failed,playedAlbums,
                                    lists={tab=2},back={back()},settings={dialog="settings"},
                                    retry={if(granted)revision++ else request.launch(permission)},
                                    actions={pending=it;dialog="actions"},page=screen.page,depth=screen.depth,
                                    albumOrder=albumOrder,changeOrder={saveOrder(albumOrderKey,it)},hazeState=hazeState)
                            }else songScreen(screen)
                        }
                    }
                }
            }
        }
        val base=colors.background
        val fade=remember(base){Brush.verticalGradient(
            0f to base.copy(alpha=0f),.42f to base.copy(alpha=.58f),1f to base)}
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .height(if(now.id.isNotEmpty())168.dp else 108.dp).background(fade))
        Column(Modifier.align(Alignment.BottomCenter).zIndex(2f)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(horizontal=16.dp)
            .padding(bottom=8.dp).widthIn(max=480.dp).fillMaxWidth(),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(now.id.isNotEmpty())MiniPlayer(hazeState,now,motion,!showFull && dialog.isEmpty())
            BottomTabs(hazeState,tab,tabs,icons,page){i->
                if(i!=tab)dockChange++
                nav.reset();tab=i;selected=null;query="";returnTab=null
            }
        }
    }
    Box(Modifier.fillMaxSize().zIndex(10f)
        .onSizeChanged{motion.height=it.height.toFloat().coerceAtLeast(1f)}){
        if(showFull && now.id.isNotEmpty()){
            val base=colors.background
            val feather=remember(base){Brush.verticalGradient(listOf(base.copy(alpha=0f),base))}
            // The page stays put; only the sheet edge travels. Feather the uncovered
            // page into the sheet colour so its edge never slices through glyphs.
            Box(Modifier.fillMaxSize().clipToBounds()){
                Box(Modifier.fillMaxWidth().height(56.dp).graphicsLayer{
                    translationY=motion.height*(1f-motion.fraction)-size.height
                    // Fade the feather as its edge reaches the bottom so removing the
                    // sheet never flashes the dock underneath.
                    alpha=(motion.fraction*motion.height/size.height).coerceIn(0f,1f)
                }.background(feather))
            }
            val song=byId[now.id]
            val album=song?.let{library.albums[it.albumKey]}?.takeIf{it.visible}
            val favoriteIds=remember(favorites){favorites.ids().toSet()}
            Full(now,motion,dialog.isEmpty(),byId,
                favorite=song!=null && song.id in favoriteIds,
                onFavorite={if(song!=null)toggleFavorite(song)},
                add=song?.let{track->{pending=track;dialog="choose"}},
                more=song?.let{track->{pending=track;dialog="actions"}},
                album=album?.let{record->{motion.to(false);openLibrary("album/"+record.albumId)}},
                close={motion.to(false)})
        }
    }
    if(dialog=="metadata")pending?.let{song->
        MetadataSheet(byId[song.id]?:song,library){dialog=""}
    }else if(dialog=="timer")TimerSheet{dialog=""}
    else if(dialog=="actions")pending?.let{song->
        val currentAlbumId=if(!showFull && tab==1 && nav.page.startsWith("album/"))
            nav.page.removePrefix("album/").toLongOrNull() else null
        SongActions(byId[song.id]?:song,library,currentAlbumId,if(shelf==null||showFull)null else ({
            Store.jobs.launch{Store.dao.save(shelf.with(shelf.ids()-song.id))}
        }),{dialog=""},{dialog="choose"},{dialog="metadata"},
            if(showFull)({dialog="timer"}) else null){route->
            dialog=""
            if(showFull)motion.to(false)
            openLibrary(route)
        }
    } else if(dialog.isNotEmpty())Dialogs(dialog,lists,shelf,songs,pending,
        {dialog=it},{if(dialog=="delete")selected=null;dialog=""})
}
// Keep the five rows in one lazy item so a reorder cannot move the scroll anchor.
@Composable private fun RecentRows(rows:List<Song>,row:@Composable (Int,Song)->Unit){
    Column(Modifier.fillMaxWidth().clipToBounds()){
        val slots=rows.mapIndexed{i,song->
            key(song.id){
                animateFloatAsState(i.toFloat(),tween(400,easing=FastOutSlowInEasing),label="Posición en recientes")
            }
        }
        rows.forEachIndexed{i,song->
            key(song.id){
                Box(Modifier.zIndex(if(i==0)1f else 0f).graphicsLayer{
                    val slot=slots[i].value
                    translationY=(slot-i)*size.height
                    // Fade only the rows crossed by the moving song, leaving the gradient visible.
                    if(i>0)alpha=kotlin.math.abs(slot-slots.first().value).coerceIn(0f,1f)
                }){row(i,song)}
            }
        }
    }
}

@Composable fun SongRow(s:Song,active:Boolean,isPlaying:Boolean=false,play:()->Unit,change:()->Unit){
    Column(Modifier.fillMaxWidth()){
        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).songPress(play,change),verticalAlignment=Alignment.CenterVertically){
            Art(s.id,Modifier.size(48.dp))
            Column(Modifier.weight(1f).padding(start=12.dp,end=8.dp)){
                Text(displayTitle(s.title),style=MaterialTheme.typography.bodyLarge,
                    fontWeight=if(active)FontWeight.SemiBold else FontWeight.Medium,
                    color=if(active)accent else colors.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(s.artist.isNotBlank() && s.artist!="Artista desconocido"){
                    Spacer(Modifier.height(4.dp))
                    Line(displayArtist(s.artist),14,color=colors.secondary)
                }
            }
            if(active){
                LiveAudioSignal(color=accent,isPlaying=isPlaying,modifier=Modifier.padding(start=4.dp,end=4.dp))
            }
            Btn(RIcons.More,stringResource(R.string.song_actions),20,muted,change)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PhaseSheet(close:()->Unit,content:@Composable ColumnScope.()->Unit){
    // One opening motion even when the content is taller than half the screen.
    ModalBottomSheet(onDismissRequest=close,containerColor=colors.background,
        sheetState=rememberBottomSheetState(SheetValue.Hidden,setOf(SheetValue.Hidden,SheetValue.Expanded)),
        shape=RoundedCornerShape(topStart=30.dp,topEnd=30.dp)){
        Feedback(LocalOptions.current[hapticKey]!=false){content()}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Dialogs(kind:String,lists:List<Shelf>,shelf:Shelf?,songs:List<Song>,pending:Song?,
                       open:(String)->Unit,close:()->Unit){
    if(kind=="settings"){
        HeaderPanel(stringResource(R.string.settings),close){
            Box(Modifier.fillMaxWidth().weight(1f).navigationBarsPadding().padding(horizontal=16.dp),contentAlignment=Alignment.TopCenter){
                Personalization{open("timer")}
            }
        }
        return
    }
    val title=when(kind){
        "choose"->stringResource(R.string.add_to_list)
        "new"->stringResource(R.string.new_list)
        "edit"->stringResource(R.string.edit_songs)
        else->stringResource(R.string.delete_list_title)
    }
    var name by rememberSaveable(kind){mutableStateOf("")}
    val editQuery=remember(kind){mutableStateOf("")}
    val editResults by remember(songs){
        derivedStateOf{
            val needle=editQuery.value.trim().lowercase(Locale.ROOT)
            if(needle.isEmpty())songs else songs.filter{
                it.title.lowercase(Locale.ROOT).contains(needle)||it.artist.lowercase(Locale.ROOT).contains(needle)
            }
        }
    }
    val editing=remember(kind,shelf?.name){
        mutableStateListOf<String>().apply{if(kind=="edit")addAll(shelf?.ids().orEmpty())}
    }
    val valid=name.isNotBlank()&&lists.none{it.name.equals(name.trim(),true)}
    PhaseSheet(close){
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal=16.dp).padding(bottom=20.dp)){
            Line(title,24,true)
            Spacer(Modifier.height(16.dp))
            when(kind){
                "new"->OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text(stringResource(R.string.name))},
                    shape=RoundedCornerShape(14.dp),singleLine=true,isError=name.isNotBlank()&&!valid)
                "choose"->{
                    val id=pending?.id.orEmpty()
                    val containing=remember(lists,id){lists.filter{ id in it.ids() }.mapTo(mutableSetOf()){it.name}}
                    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false)){
                        item(key=-1,contentType="create"){
                            TextButton({open("new")}){
                                Icon(RIcons.Add,null,Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.new_list))
                            }
                        }
                        items(lists,key={it.name},contentType={"choice"}){s->
                            val exists=s.name in containing
                            Row(Modifier.fillMaxWidth().heightIn(min=52.dp)
                                .clickable(enabled=!exists&&id.isNotEmpty()){
                                    Store.jobs.launch{Store.dao.save(s.with(s.ids()+id))}
                                    close()
                                },verticalAlignment=Alignment.CenterVertically){
                                Box(Modifier.weight(1f)){Line(displayShelfName(s.name),color=if(exists)muted else colors.onSurface)}
                                if(exists)Icon(RIcons.Check,stringResource(R.string.already_added),Modifier.size(18.dp),muted)
                            }
                        }
                    }
                }
                "edit"->{
                    Field(editQuery.value,stringResource(R.string.search_title_or_artist)){editQuery.value=it}
                    Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(if(editing.isEmpty())stringResource(R.string.no_songs_selected)
                            else pluralStringResource(R.plurals.selected_songs,editing.size,editing.size),
                            style=TimeStyle,color=muted)
                        Spacer(Modifier.weight(1f))
                        TextButton({editing.clear()},enabled=editing.isNotEmpty()){Text(stringResource(R.string.clear_selection))}
                    }
                    val checkbox=CheckboxDefaults.colors(checkedColor=colors.primary,uncheckedColor=colors.onSurfaceVariant.copy(alpha=.6f),
                        checkmarkColor=colors.onPrimary)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false)){
                        if(editResults.isEmpty())item(key="edit/empty",contentType="editEmpty"){
                            Text(stringResource(R.string.no_results),Modifier.fillMaxWidth().padding(vertical=16.dp),style=TimeStyle,color=muted)
                        }
                        items(editResults,key={it.id},contentType={"editSong"}){s->
                            val checked=s.id in editing
                            Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                                .clickable{if(checked)editing.remove(s.id) else editing.add(s.id)},
                                verticalAlignment=Alignment.CenterVertically){
                                Checkbox(checked,null,Modifier.padding(horizontal=8.dp),colors=checkbox)
                                Column(Modifier.weight(1f).padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                    Line(displayTitle(s.title));Line(displayArtist(s.artist),14,color=colors.secondary)
                                }
                            }
                        }
                    }
                }
                "delete"->Text(stringResource(R.string.delete_list_message,displayShelfName(shelf?.name.orEmpty())))
            }
            Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.End){
                TextButton(onClick=close){Text(stringResource(if(kind=="choose")R.string.close else R.string.cancel))}
                if(kind!="choose")TextButton(onClick={
                    when(kind){
                        "new"->{val item=Shelf(name.trim(),pending?.id.orEmpty());Store.jobs.launch{Store.dao.save(item)}}
                        "edit"->if(shelf!=null){val item=shelf.with(editing.toList());Store.jobs.launch{Store.dao.save(item)}}
                        "delete"->if(shelf!=null)Store.jobs.launch{Store.dao.remove(shelf)}
                    }
                    close()
                },enabled=kind!="new"||valid){
                    Text(when(kind){
                        "new"->stringResource(R.string.create)
                        "edit"->stringResource(R.string.save)
                        else->stringResource(R.string.delete)
                    })
                }
            }
        }
    }
}

@Composable private fun RowScope.PlayerAction(icon:ImageVector,label:String,action:()->Unit){
    val ink=Color.White
    val dark=colors.background.luminance()<.5f
    Row(Modifier.weight(1f).height(48.dp).clip(capsule).tactile(action)
        .padding(vertical=4.dp).background(Color(0xFF303033).copy(if(dark).66f else .88f),capsule)
        .border(1.dp,ink.copy(.20f),capsule).padding(horizontal=4.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null,Modifier.size(18.dp),ink)
        Spacer(Modifier.width(4.dp))
        Text(label,style=MaterialTheme.typography.labelMedium,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun PlayerMode(icon:ImageVector,label:String,active:Boolean,action:()->Unit){
    val press=remember{MutableInteractionSource()}
    val held by press.collectIsPressedAsState()
    val view=LocalView.current
    val ink=if(active)accent else colors.onSurface
    val tone=animateFloatAsState(when{held->.19f;active->.12f;else->0f},tween(135),label="Modo")
    Box(Modifier.size(48.dp).clip(CircleShape).pressMotion(press)
        .semantics{selected=active}
        .clickable(interactionSource=press,indication=null,role=Role.Button){view.tick();action()},
        contentAlignment=Alignment.Center){
        Box(Modifier.size(36.dp).drawBehind{drawCircle(ink.copy(tone.value))},Alignment.Center){
            Icon(icon,label,Modifier.size(20.dp),if(active)ink else ink.copy(.64f))
        }
    }
}

@Composable private fun Full(now:Now,motion:PlayerMotion,
    uncovered:Boolean,songs:Map<String,Song>,favorite:Boolean,onFavorite:()->Unit,
    add:(()->Unit)?,more:(()->Unit)?,album:(()->Unit)?,close:()->Unit){
    val secondary=colors.onSurface.copy(alpha=.84f)
    var queue by remember{mutableStateOf(false)}
    if(queue)QueueSheet(songs){queue=false}
    val scroll=rememberScrollState()
    var scrollTop by remember{mutableFloatStateOf(0f)}
    val scope=rememberCoroutineScope()
    val covers=remember{CoverMotion(scope,now.id)}
    LaunchedEffect(now.id){covers.changed(now.id)}
    val adjacent=remember(now.id){listOfNotNull(covers.adjacent(-1),covers.adjacent(1))}
    adjacent.forEach{WarmCover(it)}
    val corners=remember{RoundedCornerShape(topStart=28.dp,topEnd=28.dp)}
    // Keep the gesture outside the translated layer: pointer coordinates must stay in
    // screen space or the moving sheet feeds its own displacement back into the drag.
    // Keep the gesture outside the translated layer: pointer coordinates must stay in
    // screen space or the moving sheet feeds its own displacement back into the drag.
    Box(Modifier.fillMaxSize().playerDismiss(motion,scroll){scrollTop}.graphicsLayer{
        translationY=size.height*(1f-motion.fraction)
        val radius=translationY.toDp().coerceIn(0.dp,28.dp)
        shape=if(radius==28.dp)corners else RoundedCornerShape(topStart=radius,topEnd=radius)
        clip=radius>0.dp
    }.background(colors.background).safeDrawingPadding()){
        BoxWithConstraints(Modifier.fillMaxSize()){
            val compact=maxHeight<700.dp || maxWidth<360.dp
            val panelWidth=minOf(416.dp,(maxWidth-if(compact)32.dp else 48.dp).coerceAtLeast(1.dp))
            val reserved=if(compact)344.dp else 368.dp
            val artworkSide=minOf(panelWidth,(maxHeight-reserved).coerceAtLeast(192.dp))
            val breathingRoom=((maxHeight-artworkSide-reserved)/4).coerceIn(0.dp,32.dp)
            Column(Modifier.fillMaxSize().padding(horizontal=16.dp),
                horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.width(panelWidth).heightIn(min=56.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    SmallIcon(RIcons.KeyboardArrowDown,stringResource(R.string.close),24,close)
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                        val ink=colors.onSurface
                        Row(Modifier.background(ink.copy(.08f),capsule).border(1.dp,ink.copy(.18f),capsule)
                            .padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                            Icon(RIcons.GraphicEq,null,Modifier.size(14.dp),ink)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(if(now.running)R.string.now_playing else R.string.paused),
                                style=MaterialTheme.typography.labelMedium,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        val label=if(now.error)stringResource(R.string.playback_failed) else now.quality
                        if(label.isNotBlank())Text(label,Modifier.padding(top=4.dp),style=TimeStyle,color=secondary,fontSize=11.sp,lineHeight=15.sp,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(more!=null)SmallIcon(RIcons.More,stringResource(R.string.song_actions),22,more)
                    else Spacer(Modifier.size(40.dp))
                }
                Column(Modifier.fillMaxWidth().weight(1f)
                    .onGloballyPositioned{scrollTop=it.positionInRoot().y}
                    .verticalScroll(scroll),
                    horizontalAlignment=Alignment.CenterHorizontally){
                Spacer(Modifier.height(breathingRoom+if(compact)0.dp else 8.dp))
                Box(Modifier.size(artworkSide).clipToBounds().coverSwipe(covers)){
                    CoverPager(covers,Modifier.fillMaxSize())
                }
                Column(Modifier.width(panelWidth)){
                    Spacer(Modifier.height(breathingRoom+if(compact)16.dp else 20.dp))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f).padding(end=12.dp)){
                            Text(displayTitle(now.title),Modifier.phaseMarquee(),
                                style=if(compact)MaterialTheme.typography.headlineSmall
                                else MaterialTheme.typography.headlineMedium,color=colors.onSurface,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(now.artist.isNotBlank()){
                                Spacer(Modifier.height(4.dp))
                                Line(displayArtist(now.artist),17,color=secondary)
                            }
                        }
                        Box(Modifier.size(40.dp).clip(CircleShape).tactile(onFavorite),Alignment.Center){
                            Icon(if(favorite)RIcons.HeartFill else RIcons.Heart,
                                stringResource(if(favorite)R.string.remove_from_favorites else R.string.add_to_favorites),
                                Modifier.size(24.dp),if(favorite)colors.primary else secondary)
                        }
                    }
                    Progress(now,uncovered&&!queue)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                        verticalAlignment=Alignment.CenterVertically){
                        PlayerMode(RIcons.Shuffle,stringResource(R.string.shuffle),now.mix){Audio.shuffle(!now.mix)}
                        Btn(RIcons.SkipPrevious,stringResource(R.string.previous_track),30){covers.button(-1)}
                        val play=colors.primary
                        Box(Modifier.size(64.dp).drawWithCache{
                            val halo=Brush.radialGradient(.72f to play.copy(.18f),1f to play.copy(0f),
                                radius=size.width*0.5f+12.dp.toPx())
                            onDrawBehind{drawCircle(halo,radius=size.width*0.5f+12.dp.toPx())}
                        }.clip(CircleShape).background(play).border(1.dp,Color.White.copy(.28f),CircleShape)
                            .tactile{Audio.toggle()},contentAlignment=Alignment.Center){
                            PlaySymbol(now.running,32.dp,colors.onPrimary)
                        }
                        Btn(RIcons.SkipNext,stringResource(R.string.next_track),30){covers.button(1)}
                        PlayerMode(if(now.repeat==1)RIcons.RepeatOne else RIcons.Repeat,
                            stringResource(if(now.repeat==1)R.string.repeat_one else R.string.repeat),now.repeat!=0){
                            Audio.engine?.repeatMode=when(now.repeat){0->2;2->1;else->0}
                        }
                    }
                    Spacer(Modifier.height(breathingRoom+if(compact)8.dp else 16.dp))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        PlayerAction(RIcons.QueueMusic,stringResource(R.string.queue_label)){queue=true}
                        if(add!=null)PlayerAction(RIcons.AddCircleOutline,stringResource(R.string.add),add)
                        if(album!=null)PlayerAction(albumIcon,stringResource(R.string.album),album)
                    }
                    Spacer(Modifier.height(breathingRoom+if(compact)8.dp else 12.dp))
                }
                }
            }
        }
    }
}

@Composable private fun WarmCover(id:String?){
    if(id==null)return
    coverBitmap(id,448)
}

@Composable private fun CoverPager(covers:CoverMotion,modifier:Modifier){
    val ids=remember(covers.center,covers.neighbor){listOfNotNull(covers.center,covers.neighbor)}
    Box(modifier){
        ids.forEachIndexed{i,id->
            key(id){
                val cached=remember(id){cachedThumbnail(id)}
                val high=if(i==0)coverBitmap(id,960) else null
                val small=if(cached==null)coverBitmap(id,448) else null
                val image=high?:cached?:small
                CoverImage(image,Modifier.fillMaxSize().graphicsLayer{
                    val page=covers.offset+if(i==0)0f else covers.side.toFloat()
                    translationX=page*(size.width+12.dp.toPx())
                    alpha=1f-.12f*kotlin.math.abs(page).coerceAtMost(1f)
                },big=true)
            }
        }
    }
}

@Composable fun Progress(now:Now,visible:Boolean){
    val view=LocalView.current
    var position by remember(now.id){mutableLongStateOf(0)}
    var duration by remember(now.id){mutableLongStateOf(1)}
    var drag by remember(now.id){mutableStateOf<Float?>(null)}
    val gate=remember(now.id){SeekGate()}
    val lifecycle=LocalLifecycleOwner.current
    LaunchedEffect(now,lifecycle,visible){
        if(!visible)return@LaunchedEffect
        lifecycle.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED){
            do{
                duration=(Audio.engine?.duration?:0L).coerceAtLeast(1L)
                val observed=Audio.engine?.currentPosition?:0L
                if(gate.accept(observed,SystemClock.elapsedRealtime()))position=observed
                if(now.running)delay(500)
            }while(now.running)
        }
    }
    val time=remember(now.id){ {drag?:position.toFloat()} }
    val dragging by remember(now.id){derivedStateOf{drag!=null}}
    val seconds by remember(now.id){derivedStateOf{time().toLong()/1000}}
    ProgressSlider(time,dragging,{value->
        if(!gate.dragging)view.tick()
        gate.preview(value)
        drag=value
    },valueRange=0f..duration.toFloat(),enabled=duration>1,onValueChangeFinished={
        gate.finish(duration,SystemClock.elapsedRealtime()){target->
            Audio.engine?.seekTo(target)
        }?.let{position=it}
        drag=null
    })
    PlaybackTimes({seconds},duration/1000)
}

@Composable private fun PlaybackTimes(elapsed:()->Long,total:Long){
    fun clock(s:Long)=String.format(Locale.ROOT,"%d:%02d",s/60,s%60)
    val current=elapsed()
    Row(Modifier.fillMaxWidth().padding(bottom=16.dp),horizontalArrangement=Arrangement.SpaceBetween){
        val digits=TimeStyle.copy(color=colors.onSurface.copy(.78f))
        Text(remember(current){clock(current)},style=digits)
        Text(remember(total){clock(total)},style=digits)
    }
}

@Composable private fun ListTile(title:String,count:Int?,background:Color,open:()->Unit,
                                 detail:String?=null,artwork:@Composable BoxScope.()->Unit){
    val shape=RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().tactile{open()}){
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(background)
            .border(1.dp,Color.White.copy(alpha=.19f),shape),Alignment.Center,content=artwork)
        Spacer(Modifier.height(8.dp))
        Line(title,17,true)
        val sub=detail?:if(count!=null)pluralStringResource(R.plurals.library_song_count,count,count) else null
        if(sub!=null)Line(sub,14,color=MaterialTheme.colorScheme.onSurface.copy(alpha=.72f))
    }
}
