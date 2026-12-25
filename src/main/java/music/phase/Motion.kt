package music.phase

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.*

internal fun android.view.View.selectionTick(){
    if(android.os.Build.VERSION.SDK_INT>=34)
        performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK)
    else tick()
}

internal class PlayerMotion(private val scope:CoroutineScope,initial:Boolean,val change:(Boolean)->Unit){
    private var value by mutableFloatStateOf(if(initial)1f else 0f)
    val fraction get()=value
    val canSwipe get()=!target && fraction<=.01f
    var horizontal by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(1f)
    var target by mutableStateOf(initial)
    private var verticalJob:Job?=null
    private var horizontalJob:Job?=null
    private val travel get()=height.coerceAtLeast(1f)
    private fun centerMini(){
        horizontalJob?.cancel()
        horizontal=0f
    }
    fun drag(delta:Float){
        verticalJob?.cancel()
        if(delta==0f){centerMini();return}
        value=(value-delta/travel).coerceIn(0f,1f)
    }
    fun settle(velocity:Float){
        to(if(abs(velocity)>travel*.55f)velocity<0 else fraction+(-velocity/travel)*.12f>(if(target).68f else .32f),-velocity/travel)
    }
    fun to(open:Boolean,speed:Float=0f){
        centerMini()
        target=open
        change(open)
        verticalJob?.cancel()
        val start=value
        val end=if(open)1f else 0f
        verticalJob=scope.launch{
            if(start==end)value=end
            else{
                // Follow the release velocity instead of restarting from rest; critically
                // damped so the sheet never overshoots past the screen edge.
                val limit=sqrt(500f)*abs(end-start)
                val initial=speed.coerceIn(-limit,limit).coerceIn(-5f,5f)
                animate(start,end,initialVelocity=initial,
                    animationSpec=spring(dampingRatio=1f,stiffness=500f,visibilityThreshold=.0004f)){v,_->
                    value=v.coerceIn(0f,1f)
                }
                value=end
            }
        }
    }
    fun slide(delta:Float){
        if(!canSwipe)return
        horizontalJob?.cancel()
        val limit=height*.24f
        horizontal=(horizontal+delta).coerceIn(-limit,limit)
    }
    fun release(velocity:Float):Boolean{
        val direction=if(abs(velocity)>height*.6f)velocity else horizontal
        val ex=Audio.engine
        val skip=ex!=null && (abs(horizontal)>height*.075f||abs(velocity)>height*.6f) &&
            (if(direction<0)ex.hasNextMediaItem() else ex.hasPreviousMediaItem())
        if(skip){
            if(direction<0)ex.seekToNextMediaItem() else ex.seekToPreviousMediaItem()
        }
        horizontalJob?.cancel()
        horizontalJob=scope.launch{
            animate(horizontal,0f,animationSpec=tween(180,easing=FastOutSlowInEasing)){v,_->horizontal=v}
            horizontal=0f
        }
        return skip
    }
}

@Composable internal fun Modifier.verticalPlayer(m:PlayerMotion):Modifier {
    val latest=rememberUpdatedState(m)
    val drag=rememberDraggableState{latest.value.drag(it)}
    return draggable(drag,Orientation.Vertical,
        onDragStarted={latest.value.drag(0f)},onDragStopped={latest.value.settle(it)})
}

// Intercept vertical drags before the inner scroll can keep them, so closing the
// sheet follows the finger and content still scrolls up when the sheet is fully open.
@Composable internal fun Modifier.playerDismiss(motion:PlayerMotion,scroll:ScrollState,
    topRegionEnd:()->Float={0f}):Modifier {
    val latest=rememberUpdatedState(motion)
    val scrollState=rememberUpdatedState(scroll)
    val topEnd=rememberUpdatedState(topRegionEnd)
    return pointerInput(Unit){
        val slop=viewConfiguration.touchSlop
        awaitEachGesture{
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            val tracker=VelocityTracker()
            tracker.resetTracking()
            tracker.addPosition(down.uptimeMillis,down.position)
            val pointer=down.id
            val start=down.position
            var last=down.position
            var decided=false
            var dragging=false
            while(true){
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val change=event.changes.firstOrNull{it.id==pointer}?:break
                if(!change.pressed){
                    if(dragging){
                        tracker.addPosition(change.uptimeMillis,change.position)
                        latest.value.settle(tracker.calculateVelocity().y)
                    }
                    break
                }
                change.historical.forEach{tracker.addPosition(it.uptimeMillis,it.position)}
                val position=change.position
                if(!decided){
                    val dx=position.x-start.x
                    val dy=position.y-start.y
                    if(abs(dx)<slop && abs(dy)<slop){
                        last=position
                        tracker.addPosition(change.uptimeMillis,position)
                        continue
                    }
                    decided=true
                    val m=latest.value
                    // The header sits outside the scroll, so it can always pull the sheet down.
                    val outsideScroll=start.y<topEnd.value()
                    val canDrag=if(dy>0)(outsideScroll || scrollState.value.value<=0) && m.fraction>0f
                        else m.fraction<1f
                    if(abs(dx)>=abs(dy) || !canDrag)break
                    dragging=true
                    m.drag(0f)
                    change.consume()
                    // Drop the touch-slop distance so the sheet does not jump on grab.
                    m.drag(dy-(if(dy>0f) slop else -slop))
                    last=position
                    tracker.addPosition(change.uptimeMillis,position)
                    continue
                }
                change.consume()
                val delta=position-last
                last=position
                tracker.addPosition(change.uptimeMillis,position)
                latest.value.drag(delta.y)
            }
        }
    }
}

@Composable internal fun Modifier.miniGestures(m:PlayerMotion):Modifier {
    val view=LocalView.current
    val haptics=LocalOptions.current[hapticKey]!=false
    val latest=rememberUpdatedState(m)
    val drag=rememberDraggableState{delta->val motion=latest.value;if(motion.canSwipe)motion.slide(delta)}
    return verticalPlayer(latest.value)
        .draggable(drag,Orientation.Horizontal,
            onDragStarted={val motion=latest.value;if(motion.canSwipe)motion.slide(0f)},
            onDragStopped={val motion=latest.value;if(motion.canSwipe && motion.release(it) && haptics)view.selectionTick()})
}

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun Modifier.phaseMarquee():Modifier{
    val motion=LocalOptions.current[motionKey]?:0
    return if(motion==0) basicMarquee(initialDelayMillis=1500,iterations=Int.MAX_VALUE,velocity=24.dp) else this
}

// Buttons keep their own indication and shape. Only rows paint a selection tint.
@Composable internal fun Modifier.pressMotion(source:MutableInteractionSource,row:Boolean=false):Modifier{
    val pressed by source.collectIsPressedAsState()
    val scale=animateFloatAsState(if(!pressed)1f else if(row).982f else .965f,spring(.83f,380f),label="Pulsación")
    val layer=graphicsLayer{scaleX=scale.value;scaleY=scale.value}
    if(!row)return layer
    val ink=colors.onSurface
    val tint=animateFloatAsState(if(pressed).055f else 0f,tween(if(pressed)90 else 190),label="Fila")
    return layer.drawWithContent{
        if(tint.value>0f)drawRoundRect(ink.copy(tint.value),
            cornerRadius=androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
        drawContent()
    }
}

@Composable internal fun Modifier.tactile(click:()->Unit):Modifier{
    val interaction=remember{MutableInteractionSource()}
    val view=LocalView.current
    return pressMotion(interaction).clickable(interactionSource=interaction,indication=null){
        view.tick();click()
    }
}

@Composable internal fun Modifier.songPress(play:()->Unit,actions:()->Unit):Modifier{
    val source=remember{MutableInteractionSource()}
    val view=LocalView.current
    return pressMotion(source,row=true).combinedClickable(
        interactionSource=source,indication=null,onLongClickLabel=stringResource(R.string.song_actions),
        onLongClick=actions,onClick={view.tick();play()})
}

@Composable internal fun AlbumTile(album:Album,modifier:Modifier,open:()->Unit){
    val source=remember{MutableInteractionSource()}
    val pressed by source.collectIsPressedAsState()
    val view=LocalView.current
    val scale=animateFloatAsState(if(pressed).97f else 1f,spring(.86f,410f),label="Carátula")
    val shade=animateFloatAsState(if(pressed).12f else 0f,tween(140),label="Sombra de portada")
    Column(modifier.clickable(interactionSource=source,indication=null){view.tick();open()}){
        Art(album.tracks.first().id,Modifier.fillMaxWidth().aspectRatio(1f)
            .graphicsLayer{scaleX=scale.value;scaleY=scale.value}
            .drawWithContent{
                drawContent()
                if(shade.value>0f)drawRoundRect(Color.Black.copy(shade.value),
                    cornerRadius=androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
            },px=448)
        Spacer(Modifier.height(8.dp))
        Line(album.title,16,true)
        Spacer(Modifier.height(4.dp))
        Line(album.artist,14,color=colors.secondary)
    }
}

@Composable internal fun PlaySymbol(running:Boolean,size:Dp,ink:Color){
    val scale=remember{Animatable(1f)}
    var previous by remember{mutableStateOf(running)}
    LaunchedEffect(running){
        if(previous==running)return@LaunchedEffect
        previous=running
        scale.animateTo(.88f,tween(55))
        scale.animateTo(1f,spring(.85f,540f))
    }
    Icon(if(running)RIcons.Pause else RIcons.PlayArrow,stringResource(if(running)R.string.pause else R.string.play),
        Modifier.size(size).graphicsLayer{scaleX=scale.value;scaleY=scale.value},ink)
}

internal val LocalBarsCovered=compositionLocalOf{false}

@Composable internal fun LiveAudioSignal(
    color:Color=colors.primary,
    isPlaying:Boolean=true,
    modifier:Modifier=Modifier
){
    val covered=LocalBarsCovered.current || (LocalOptions.current[motionKey]?:0)!=0
    val owner=LocalLifecycleOwner.current
    var resumed by remember(owner){mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(owner){
        val observer=LifecycleEventObserver{_,_->
            resumed=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    val animate=isPlaying && !covered && resumed
    val bars=if(animate){
        val transition=rememberInfiniteTransition(label="liveAudioSignal")
        List(3){index->
            transition.animateFloat(
                initialValue=.25f,
                targetValue=1f,
                animationSpec=infiniteRepeatable(
                    animation=tween(650,delayMillis=index*130,easing=FastOutSlowInEasing),
                    repeatMode=RepeatMode.Reverse),
                label="bar$index")
        }
    }else null
    Canvas(modifier.width(14.dp).height(16.dp)){
        val width=3.dp.toPx()
        val gap=2.5.dp.toPx()
        repeat(3){index->
            val fraction=when{
                bars==null->when(index){0->.40f;1->.72f;else->.52f}
                else->bars[index].value
            }
            val bar=size.height*fraction
            drawRoundRect(color,
                topLeft=androidx.compose.ui.geometry.Offset(index*(width+gap),(size.height-bar)/2f),
                size=androidx.compose.ui.geometry.Size(width,bar),
                cornerRadius=androidx.compose.ui.geometry.CornerRadius(width/2f))
        }
    }
}

// Keep one animation across rapid keystrokes, outside the keyed list of results.
@Composable internal fun Modifier.resultsEntrance(order:Any?,filter:String=""):Modifier{
    var previous by remember{mutableStateOf<Animatable<Float,AnimationVector1D>?>(null)}
    val progress=remember(order,filter){
        val last=previous
        when{
            last==null->Animatable(1f)
            last.isRunning->last
            else->Animatable(0f)
        }
    }
    SideEffect{previous=progress}
    LaunchedEffect(progress){
        if(progress.value<1f)progress.animateTo(1f,tween(340,easing=CubicBezierEasing(.22f,.65f,.28f,1f)))
    }
    val complete by remember(progress){derivedStateOf{progress.value>=1f}}
    if(complete)return this
    return clipToBounds().graphicsLayer{
        val remaining=1f-progress.value
        alpha=1f-.32f*remaining
        translationY=18.dp.toPx()*remaining
    }
}
