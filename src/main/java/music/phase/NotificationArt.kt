package music.phase

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.datasource.DataSourceBitmapLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

// Decode embedded artwork first, then try the album URI. An album ID alone
// doesn't mean MediaStore has a readable cover.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NotificationArt(context:Context):BitmapLoader {
    private val source=DataSourceBitmapLoader(context)
    private fun fallback():ListenableFuture<Bitmap> = Futures.immediateFuture(placeholder)
    private fun recover(task:ListenableFuture<Bitmap>,other:()->ListenableFuture<Bitmap>)=
        Futures.catchingAsync(task,Exception::class.java,{other()},MoreExecutors.directExecutor())

    override fun supportsMimeType(mimeType:String)=source.supportsMimeType(mimeType)
    override fun loadBitmap(uri:Uri)=recover(source.loadBitmap(uri)){fallback()}
    override fun decodeBitmap(data:ByteArray)=recover(source.decodeBitmap(data)){fallback()}
    override fun loadBitmapFromMetadata(metadata:MediaMetadata):ListenableFuture<Bitmap>{
        fun album()=metadata.artworkUri?.let{loadBitmap(it)}?:fallback()
        return metadata.artworkData?.let{recover(source.decodeBitmap(it)){album()}}?:album()
    }

    private companion object {
        val placeholder:Bitmap by lazy { createPlaceholder(384) }

        fun createPlaceholder(size:Int):Bitmap {
            val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.drawColor(Color.rgb(0x22,0x22,0x25))
            val border=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style=Paint.Style.STROKE
                strokeWidth=2f
                color=Color.argb(30,255,255,255)
            }
            canvas.drawRect(1f,1f,size-1f,size-1f,border)
            val note=Path().apply {
                // Same geometry as RIcons.DoubleNote (24x24 viewBox).
                moveTo(7f,6f)
                quadTo(7f,4.8f,8.2f,4.6f)
                lineTo(19.7f,2.4f)
                quadTo(21f,2.2f,21f,3.5f)
                lineTo(21f,16.2f)
                cubicTo(21f,20.8f,13.3f,21.3f,13.3f,17.5f)
                cubicTo(13.3f,15.4f,15.6f,14.3f,19f,14.3f)
                lineTo(19f,7.5f)
                lineTo(9f,9.4f)
                lineTo(9f,18.2f)
                cubicTo(9f,22.8f,1.3f,23.3f,1.3f,19.5f)
                cubicTo(1.3f,17.4f,3.6f,16.3f,7f,16.3f)
                close()
            }
            val bounds=RectF()
            note.computeBounds(bounds,true)
            val scale=(size*0.38f)/maxOf(bounds.width(),bounds.height())
            val matrix=Matrix().apply {
                postTranslate(-bounds.centerX(),-bounds.centerY())
                postScale(scale,scale)
                postTranslate(size/2f,size/2f)
            }
            note.transform(matrix)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style=Paint.Style.FILL
                color=Color.rgb(0xB2,0xB2,0xBA)
            }
            canvas.drawPath(note,paint)
            return bitmap
        }
    }
}
