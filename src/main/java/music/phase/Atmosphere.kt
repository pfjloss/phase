package music.phase

import android.graphics.Bitmap
import android.graphics.Color as Pixel
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

internal fun View.tick() {
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

private data class AlbumPalette(val dark:Color,val light:Color)
private val NeutralPalette=AlbumPalette(Color.Transparent,Color.Transparent)

private object ArtworkColors {
    // Keep only small palettes. Sampling runs off the UI thread, outside the LRU lock.
    private val cache=LruCache<String,AlbumPalette>(512)
    private val locks=Array(8){Any()}
    fun lookup(key:String)=cache.get(key)
    fun get(key:String,source:Bitmap)=synchronized(locks[key.hashCode() and 7]){
        lookup(key)?:sample(source).also{cache.put(key,it)}
    }

    private fun sample(source:Bitmap):AlbumPalette {
        val cpu=if(source.config==Bitmap.Config.HARDWARE)
            source.copy(Bitmap.Config.ARGB_8888,false) ?: return NeutralPalette
            else source
        val pixels=IntArray(256)
        try{
            val tiny=Bitmap.createScaledBitmap(cpu,16,16,true)
            try{
                tiny.getPixels(pixels,0,16,0,0,16,16)
            }finally{
                if(tiny!==cpu && tiny!==source)tiny.recycle()
            }
        }finally{
            if(cpu!==source)cpu.recycle()
        }
        // 24 bins (15° each) keep reds and cyans pure without drifting toward neighboring hues.
        val bins=24
        val w=FloatArray(bins)
        val r=FloatArray(bins);val g=FloatArray(bins);val b=FloatArray(bins)
        var neutralWeight=0f
        val hsv=FloatArray(3)
        for(p in pixels){
            if(Pixel.alpha(p)<128)continue
            Pixel.colorToHSV(p,hsv)
            if(hsv[1]<.14f || hsv[2]<.10f){
                neutralWeight+=.5f
                continue
            }
            val bin=((hsv[0]+7.5f)/15f).toInt()%bins
            val weight=.35f+hsv[1]
            w[bin]+=weight
            r[bin]+=weight*Pixel.red(p)
            g[bin]+=weight*Pixel.green(p)
            b[bin]+=weight*Pixel.blue(p)
        }
        val chromaticTotal=w.sum()
        val total=chromaticTotal+neutralWeight
        if(total<=0f || chromaticTotal<total*.12f)return NeutralPalette
        val best=w.indices.maxBy{w[it]}
        if(w[best]<total*.04f)return NeutralPalette
        val main=FloatArray(3)
        Pixel.RGBToHSV(
            (r[best]/w[best]).toInt().coerceIn(0,255),
            (g[best]/w[best]).toInt().coerceIn(0,255),
            (b[best]/w[best]).toInt().coerceIn(0,255),
            main
        )
        if(main[1]<.14f || main[2]<.08f)return NeutralPalette
        // Preserve the exact sampled hue for both dark and light halos.
        val hue=main[0]
        val dark=Color(Pixel.HSVToColor(floatArrayOf(hue,main[1].coerceIn(.36f,.84f),main[2].coerceIn(.50f,.78f))))
        val light=Color(Pixel.HSVToColor(floatArrayOf(hue,(main[1]*.82f).coerceIn(.28f,.68f),main[2].coerceIn(.76f,.92f))))
        return AlbumPalette(dark,light)
    }
}

@Composable internal fun AlbumHalo(
    id:String,
    albumId:Long?,
    bitmap:Bitmap?,
    listState:LazyListState,
    modifier:Modifier=Modifier
){
    val dark=colors.background.luminance()<.5f
    val key=if(albumId!=null && albumId>0)"album/$albumId" else id
    val source=remember(id,bitmap){cachedThumbnail(id)?:bitmap}
    val cached=ArtworkColors.lookup(key)
    val palette by key(key){
        produceState(cached,key,source){
            if(source==null || value!=null)return@produceState
            value=withContext(Dispatchers.Default){
                try{ArtworkColors.get(key,source)}catch(e:RuntimeException){
                    if(e is CancellationException)throw e
                    NeutralPalette
                }
            }
        }
    }
    val current=palette?:return
    val target=if(dark)current.dark else current.light
    if(target.alpha<=.001f)return
    val tint by key(key){
        animateColorAsState(target,tween(420,easing=FastOutSlowInEasing),label="AlbumHaloColor")
    }
    val density=LocalDensity.current
    val headerPx=with(density){72.dp.toPx()}
    val topInsetPx=max(
        WindowInsets.statusBars.getTop(density).toFloat(),
        WindowInsets.displayCutout.getTop(density).toFloat()
    )
    Box(modifier.fillMaxSize()){
        Spacer(
            Modifier.matchParentSize()
                .graphicsLayer{
                    val scrolledPastHeader=listState.firstVisibleItemIndex>0
                    val rawOffset=listState.firstVisibleItemScrollOffset.toFloat()
                    val coverSize=min(360.dp.toPx(),(size.width-32.dp.toPx())*.84f)
                    val fadeDistance=(coverSize+120.dp.toPx()).coerceAtLeast(1f)
                    if(scrolledPastHeader || rawOffset>=fadeDistance){
                        translationY=-fadeDistance
                        alpha=0f
                        return@graphicsLayer
                    }
                    val progress=(rawOffset/fadeDistance).coerceIn(0f,1f)
                    // Move the halo upward with the cover and fade cleanly to the solid background.
                    translationY=-rawOffset
                    val remaining=1f-progress
                    alpha=remaining*remaining
                }
                .drawWithCache{
                    val coverSize=min(360.dp.toPx(),(size.width-32.dp.toPx())*.84f)
                    val centerY=topInsetPx+headerPx+coverSize*.5f
                    val center=Offset(size.width*.5f,centerY)
                    // Extend past y = 0 behind the status bar with smooth falloff to transparent.
                    val cornerDist=hypot(size.width*.5f,centerY)
                    val radius=max(max(size.width*.94f,coverSize*1.25f),cornerDist*1.18f)
                    val brush=if(dark){
                        Brush.radialGradient(
                            0.00f to tint.copy(alpha=.48f),
                            0.28f to tint.copy(alpha=.36f),
                            0.54f to tint.copy(alpha=.19f),
                            0.76f to tint.copy(alpha=.07f),
                            0.91f to tint.copy(alpha=.015f),
                            1.00f to Color.Transparent,
                            center=center,
                            radius=radius
                        )
                    }else{
                        Brush.radialGradient(
                            0.00f to tint.copy(alpha=.28f),
                            0.30f to tint.copy(alpha=.20f),
                            0.56f to tint.copy(alpha=.095f),
                            0.78f to tint.copy(alpha=.028f),
                            1.00f to Color.Transparent,
                            center=center,
                            radius=radius
                        )
                    }
                    onDrawBehind{
                        drawCircle(brush,radius=radius,center=center)
                    }
                }
        )
    }
}
