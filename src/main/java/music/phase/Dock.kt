package music.phase

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import kotlin.math.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player as MediaPlayer
import dev.chrisbanes.haze.*
import dev.chrisbanes.haze.glass.*
import kotlinx.coroutines.*
import java.util.Locale

internal val accent:Color @Composable get()=colors.primary

@OptIn(ExperimentalHazeApi::class)
@Composable internal fun Modifier.glass(hazeState:HazeState?,clipShape:RoundedCornerShape=CircleShape):Modifier{
    val base=colors.background
    val dark=base.luminance()<.5f
    val tint=if(dark)Color(0xFF18181A).copy(alpha=.72f) else Color.White.copy(.90f)
    val fallback=if(dark)Color(0xEF202024) else Color(0xEFFFFFFF)
    val style=remember(base,clipShape,tint,fallback){
        GlassStyle.regular.then {
            shape(clipShape)
            backgroundColor(base)
            optics{copy(blurRadius=OpticalSizeValue.Fixed(14.dp))}
            tint(tint)
            fallbackColor(fallback)
            specularIntensity(.14f)
        }
    }
    val rim=remember(base){Brush.verticalGradient(when{
        base==Color.Black->listOf(Color.White.copy(.23f),Color.White.copy(.15f),Color.White.copy(.21f))
        dark->listOf(Color.White.copy(.18f),Color.White.copy(.10f),Color.White.copy(.16f))
        else->listOf(Color.Black.copy(.15f),Color.Black.copy(.18f),Color.Black.copy(.22f))
    })}
    val body=if(hazeState!=null) Modifier.hazeGlass(input=HazeInput.Sources(hazeState),style=style,
        performanceMode=HazePerformanceMode.Default) else Modifier.background(tint,clipShape)
    return border(.75.dp,rim,clipShape).then(body).clip(clipShape)
}

@Composable internal fun HeaderAction(icon:ImageVector,label:String,hazeState:HazeState?=null,action:()->Unit){
    val ink=colors.onSurface
    Box(Modifier.size(40.dp).glass(hazeState).tactile(action),Alignment.Center){
        Icon(icon,label,Modifier.size(22.dp).offset(x=if(icon==RIcons.ArrowBack)(-.5).dp else 0.dp),ink)
    }
}

@Composable internal fun HeaderBack(back:()->Unit,hazeState:HazeState?=null){
    HeaderAction(RIcons.ArrowBack,stringResource(R.string.back),hazeState,back)
    Spacer(Modifier.width(12.dp))
}

@Composable internal fun BottomTabs(state:HazeState,tab:Int,tabs:List<String>,icons:List<ImageVector>,page:State<Float>,change:(Int)->Unit){
    val dark=colors.background.luminance()<.5f
    val active=accent
    val other=if(dark)Color(0xFFCDCDD1) else Color(0xFF505056)
    val view=LocalView.current
    val current by rememberUpdatedState(tab)
    val choose by rememberUpdatedState(change)
    var dragPosition by remember{mutableFloatStateOf(tab.toFloat())}
    var correction by remember{mutableFloatStateOf(0f)}
    var dragging by remember{mutableStateOf(false)}
    var settle by remember{mutableIntStateOf(0)}
    val sources=remember(tabs.size){List(tabs.size){MutableInteractionSource()}}
    val pressed=sources.map{it.collectIsPressedAsState().value}.indexOf(true)
    val held=dragging || pressed>=0
    val expansion by animateFloatAsState(if(held)1f else 0f,
        spring(.72f,Spring.StiffnessMediumLow),label="Expansión de lente")
    val shape=remember{RoundedCornerShape(percent=50)}
    val hovered by remember{derivedStateOf{dragPosition.roundToInt()}}
    val preview=if(dragging)hovered else tab
    // A drag can end between slots. Decay only that difference on the page spring.
    LaunchedEffect(settle,dragging){
        if(!dragging && correction!=0f){
            animate(correction,0f,animationSpec=tabSpring<Float>()){value,_->correction=value}
        }
    }
    val lens=remember(dark){Brush.verticalGradient(if(dark)
        listOf(Color.White.copy(.18f),Color.White.copy(.09f))
        else listOf(Color(0x15303038),Color(0x28303038)))}
    Box(Modifier.fillMaxWidth().height(54.dp).glass(state)
        .pointerInput(tabs.size){
            detectHorizontalDragGestures(
                onDragStart={dragPosition=page.value+correction;dragging=true},
                onDragCancel={correction=dragPosition-page.value;dragging=false;settle++},
                onDragEnd={
                    val destination=dragPosition.roundToInt()
                    correction=dragPosition-page.value
                    dragging=false;settle++
                    if(destination!=current)choose(destination)
                }
            ){event,dragAmount->
                event.consume()
                val edge=4.dp.toPx()
                val slotWidth=(size.width-2*edge)/tabs.size
                if(slotWidth>0f){
                    val next=(dragPosition+dragAmount/slotWidth).coerceIn(0f,tabs.lastIndex.toFloat())
                    if(next.roundToInt()!=dragPosition.roundToInt())view.selectionTick()
                    dragPosition=next
                }
            }
        }){
        Box(Modifier.fillMaxSize().padding(4.dp)){
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f/tabs.size).graphicsLayer{
                val zoom=1f+.08f*expansion.coerceIn(0f,1f)
                scaleX=zoom
                scaleY=zoom
                // Keep both rounded caps inside the dock even at the outer stops.
                val extra=size.width*(zoom-1f)*.5f
                val range=size.width*tabs.lastIndex
                val position=if(dragging)dragPosition else page.value+correction
                translationX=extra+(range-2f*extra)*position.coerceIn(0f,tabs.lastIndex.toFloat())/tabs.lastIndex
            }.clip(shape).background(lens,shape)
                .drawWithCache{
                    val stroke=Stroke(.75.dp.toPx()*2f)
                    val radius=CornerRadius(size.minDimension/2f)
                    onDrawBehind{
                        val glow=expansion.coerceIn(0f,1f)
                        drawRoundRect(Color.White.copy(.045f*glow),cornerRadius=radius)
                        drawRoundRect(Color.White.copy(.18f+.13f*glow),cornerRadius=radius,style=stroke)
                    }
                })
        }
        Row(Modifier.fillMaxSize().padding(horizontal=4.dp)){
            tabs.forEachIndexed{i,t->
                val tint by animateColorAsState(if(preview==i)active else other,tween(90),label="Acento")
                Column(Modifier.weight(1f).fillMaxHeight().semantics{selected=tab==i;role=Role.Tab}
                    .clickable(interactionSource=sources[i],indication=null){view.tick();change(i)},horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.Center){
                    Icon(icons[i],null,Modifier.size(22.dp),tint)
                    Text(displayPageName(t),style=MaterialTheme.typography.labelSmall,maxLines=1,color=tint,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable internal fun MiniPlayer(state:HazeState,now:Now,motion:PlayerMotion,visible:Boolean){
    Box(Modifier.fillMaxWidth().height(52.dp)
        .glass(state).miniGestures(motion)
        .clickable(interactionSource=null,indication=null){motion.to(true)}){
        MiniContent(now,motion,visible)
    }
}

@Composable private fun BoxScope.MiniContent(now:Now,motion:PlayerMotion,visible:Boolean){
    val swipe=Modifier.graphicsLayer{translationX=motion.horizontal}
    Row(Modifier.fillMaxSize().clipToBounds().padding(start=12.dp,end=4.dp),
        verticalAlignment=Alignment.CenterVertically){
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
            Art(now.id,Modifier.size(36.dp).then(swipe))
            Column(Modifier.weight(1f).then(swipe).padding(horizontal=12.dp)){
                Text(displayTitle(now.title),Modifier.phaseMarquee(),style=MaterialTheme.typography.titleSmall,
                    maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=colors.onSurface)
                if(now.artist.isNotBlank()&&now.artist!="Artista desconocido")
                    Text(displayArtist(now.artist),style=MaterialTheme.typography.bodySmall,maxLines=1,color=colors.secondary,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        MiniTime(now,visible,Modifier.padding(start=6.dp,end=2.dp))
        Box(Modifier.size(48.dp).clip(CircleShape).tactile{Audio.toggle()},Alignment.Center){
            PlaySymbol(now.running,28.dp,colors.onSurface)
        }
    }
    MiniProgress(now,visible,Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        .padding(horizontal=16.dp).height(2.dp))
}

@Composable private fun MiniTime(now:Now,visible:Boolean,modifier:Modifier=Modifier){
    if(now.id.isBlank())return
    val player=Audio.engine
    var position by remember(now.id,player,visible){
        mutableLongStateOf(player?.currentPosition?.takeIf{it>=0L}?:0L)
    }
    val lifecycle=LocalLifecycleOwner.current
    LaunchedEffect(player,lifecycle,now.id,now.running,visible){
        if(!visible)return@LaunchedEffect
        fun update(){
            position=player?.currentPosition?.takeIf{it>=0L}?:0L
        }
        update()
        if(player==null || !now.running)return@LaunchedEffect
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            val listener=object:MediaPlayer.Listener{
                override fun onEvents(player:MediaPlayer,events:MediaPlayer.Events){update()}
            }
            player.addListener(listener)
            try{
                update()
                while(isActive){delay(500);update()}
            }finally{player.removeListener(listener)}
        }
    }
    Text(formatPillTime(position),modifier,style=MaterialTheme.typography.labelSmall.copy(fontFeatureSettings="tnum"),
        color=colors.secondary.copy(alpha=.78f),maxLines=1,softWrap=false)
}

private fun formatPillTime(ms:Long):String{
    val totalSeconds=ms.coerceAtLeast(0L)/1000L
    val hours=totalSeconds/3600
    val minutes=(totalSeconds%3600)/60
    val seconds=totalSeconds%60
    return if(hours>0)String.format(Locale.ROOT,"%d:%02d:%02d",hours,minutes,seconds)
        else String.format(Locale.ROOT,"%d:%02d",minutes,seconds)
}

@Composable private fun MiniProgress(now:Now,visible:Boolean,modifier:Modifier){
    val player=Audio.engine?:return
    val owner=LocalLifecycleOwner.current
    val ink=accent
    fun progress():Float{
        val duration=player.duration
        return if(duration>0)(player.currentPosition.toFloat()/duration).coerceIn(0f,1f) else 0f
    }
    var fraction by remember(now.id,player,visible){mutableFloatStateOf(progress())}
    LaunchedEffect(player,owner,now.id,now.running,visible){
        if(!visible)return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            fun update(){fraction=progress()}
            val listener=object:MediaPlayer.Listener{
                override fun onEvents(player:MediaPlayer,events:MediaPlayer.Events){update()}
            }
            player.addListener(listener)
            try{
                update()
                if(now.running)while(isActive){delay(500);update()} else awaitCancellation()
            }finally{player.removeListener(listener)}
        }
    }
    Canvas(modifier){
        val radius=CornerRadius(size.height/2f)
        drawRoundRect(ink.copy(alpha=.20f),cornerRadius=radius)
        drawRoundRect(ink,size=size.copy(width=size.width*fraction),cornerRadius=radius)
    }
}
