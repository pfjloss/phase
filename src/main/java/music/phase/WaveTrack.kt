package music.phase

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

/** Keep Material's touch, key and accessibility handling; draw both parts ourselves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ProgressSlider(
    value:()->Float, dragging:Boolean, onValueChange:(Float)->Unit,
    valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean,onValueChangeFinished:()->Unit
){
    val ink=accent
    val track=colors.onSurface.copy(.12f)
    val shine=remember(ink){Brush.horizontalGradient(listOf(ink,ink.copy(.62f)))}
    val input=remember{MutableInteractionSource()}
    val pressed by input.collectIsPressedAsState()
    val pulled by input.collectIsDraggedAsState()
    val touching=dragging||pressed||pulled
    // The touch target stays fixed. Only the capsule responds to tension.
    val tension=animateFloatAsState(if(touching)1f else 0f,spring(.68f,650f),label="Tensión")
    val current=value()
    val slider=remember(valueRange){SliderState(current,0,valueRange)}
    slider.value=current
    Slider(state=slider,onValueChange=onValueChange,enabled=enabled,
        onValueChangeFinished=onValueChangeFinished,interactionSource=input,
        modifier=Modifier.fillMaxWidth().height(48.dp),
        thumb={Spacer(Modifier.size(0.dp,14.dp))},
        track={state->
            Canvas(Modifier.fillMaxWidth().height(14.dp)){
                val y=center.y
                val height=(12f+2f*tension.value).dp.toPx()
                val span=valueRange.endInclusive-valueRange.start
                val progress=if(span>0f)((state.value-valueRange.start)/span).coerceIn(0f,1f) else 0f
                val xEnd=size.width*progress
                val top=Offset(0f,y-height/2)
                val radius=CornerRadius(height/2)
                drawRoundRect(track,top,Size(size.width,height),radius)
                if(xEnd>0f)drawRoundRect(shine,top,Size(xEnd,height),radius)
            }
        })
}
