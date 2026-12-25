package music.phase

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.*

// One page is the distance between cover centers. Positive offsets reveal the previous track.
internal class CoverMotion(private val scope:CoroutineScope,id:String){
    var center by mutableStateOf(id)
        private set
    var neighbor by mutableStateOf<String?>(null)
        private set
    var side by mutableIntStateOf(0)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling:Job?=null
    private var dragging=false
    private var hint=0
    private var speed=0f

    internal fun adjacent(direction:Int):String?{
        val player=Audio.engine?:return null
        val index=if(direction>0)player.nextMediaItemIndex else player.previousMediaItemIndex
        if(index !in 0 until player.mediaItemCount || index==player.currentMediaItemIndex)return null
        return player.getMediaItemAt(index).mediaId
    }

    private fun settle(velocity:Float=0f){
        settling?.cancel()
        settling=scope.launch{
            animate(offset,0f,initialVelocity=velocity.coerceIn(-3f,3f),
                animationSpec=spring(1f,850f,visibilityThreshold=.001f)){x,_->
                offset=if(side>0)x.coerceIn(-1f,0f) else x.coerceIn(0f,1f)
            }
            offset=0f
            neighbor=null
            side=0
        }
    }

    fun begin(){
        settling?.cancel()
        dragging=true
    }
    fun drag(delta:Float){
        if(!dragging)return
        // Undo edge resistance before changing direction, so the cover follows the finger back.
        val next=(if(neighbor==null)offset/.22f else offset)+delta
        val direction=if(next<0f)1 else -1
        if(side!=direction){
            side=direction
            neighbor=adjacent(direction)
        }
        offset=if(neighbor==null)(next*.22f).coerceIn(-.08f,.08f)
            else next.coerceIn(-1f,1f)
    }
    fun cancel(){
        if(dragging){dragging=false;settle()}
    }
    fun release(velocity:Float):Boolean{
        if(!dragging)return false
        dragging=false
        val player=Audio.engine
        val commit=if(abs(velocity)>1.05f)velocity*side<0 else abs(offset)>=.28f
        if(commit && player!=null && player.currentMediaItem?.mediaId==center &&
            neighbor!=null && adjacent(side)==neighbor){
            speed=velocity
            hint=side
            if(side>0)player.seekToNextMediaItem() else player.seekToPreviousMediaItem()
            if(player.currentMediaItem?.mediaId==neighbor){
                changed(requireNotNull(neighbor))
                return true
            }
            speed=0f
            hint=0
        }
        settle()
        return false
    }

    fun button(direction:Int){
        val player=Audio.engine?:return
        hint=direction
        if(direction<0)player.seekToPrevious()
        else if(player.hasNextMediaItem())player.seekToNextMediaItem()
        if(player.currentMediaItem?.mediaId==center)hint=0
    }

    // Rebase both covers at exactly their existing screen positions on a committed swipe.
    fun changed(id:String){
        if(id==center){
            if(hint!=0)settle()
            hint=0
            speed=0f
            return
        }
        dragging=false
        val direction=when{
            hint!=0->hint
            adjacent(-1)==center->1
            adjacent(1)==center->-1
            else->1
        }
        val carried=if(id==neighbor && direction==side)offset else 0f
        neighbor=center
        center=id
        side=-direction
        offset=direction+carried
        settle(speed)
        hint=0
        speed=0f
    }
}

@Composable internal fun Modifier.coverSwipe(motion:CoverMotion):Modifier{
    val view=LocalView.current
    return pointerInput(motion){
        val slop=viewConfiguration.touchSlop
        awaitEachGesture{
            val down=awaitFirstDown(requireUnconsumed=false)
            val tracker=VelocityTracker()
            tracker.resetTracking()
            tracker.addPosition(down.uptimeMillis,down.position)
            val pointer=down.id
            val start=down.position
            var last=down.position
            var decided=false
            var stride=1f
            while(true){
                val event=awaitPointerEvent()
                val change=event.changes.firstOrNull{it.id==pointer}?:break
                if(!change.pressed){
                    if(decided && motion.release(tracker.calculateVelocity().x/stride))view.selectionTick()
                    else if(!decided)motion.cancel()
                    break
                }
                if(!decided && change.isConsumed){
                    motion.cancel()
                    break
                }
                val position=change.position
                if(!decided){
                    val dx=position.x-start.x
                    val dy=position.y-start.y
                    if(abs(dx)<slop && abs(dy)<slop){
                        last=position
                        tracker.addPosition(change.uptimeMillis,position)
                        continue
                    }
                    // Vertical drags belong to the sheet or the content scroll.
                    if(abs(dx)<abs(dy)){
                        motion.cancel()
                        break
                    }
                    decided=true
                    change.consume()
                    stride=size.width+12.dp.toPx()
                    motion.begin()
                    motion.drag(dx/stride)
                    last=position
                    tracker.addPosition(change.uptimeMillis,position)
                    continue
                }
                change.consume()
                val delta=position-last
                last=position
                tracker.addPosition(change.uptimeMillis,position)
                motion.drag(delta.x/stride)
            }
        }
    }
}
