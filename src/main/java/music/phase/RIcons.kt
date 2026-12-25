package music.phase

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.unit.dp

// Phase's 24 dp glyphs use rounded strokes; transport controls use solid shapes.
object RIcons {
    private fun glyph(name:String, data:String, solid:Boolean=false):ImageVector {
        val ink=SolidColor(Color.Black)
        return ImageVector.Builder(name,24.dp,24.dp,24f,24f).apply {
            addPath(pathData=PathParser().parsePathString(data).toNodes(),
                fill=if(solid)ink else null,stroke=if(solid)null else ink,
                strokeLineWidth=1.85f,strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
        }.build()
    }
    private const val ring="M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 Z "
    private const val repeatPath="M3 11 V9 Q3 6 6 6 H21 L18 3 M21 6 L18 9 M21 13 V15 Q21 18 18 18 H3 L6 21 M3 18 L6 15"
    val More=glyph("More","M12 3.4a1.6 1.6 0 1 1 0 3.2a1.6 1.6 0 1 1 0 -3.2 M12 10.4a1.6 1.6 0 1 1 0 3.2a1.6 1.6 0 1 1 0 -3.2 M12 17.4a1.6 1.6 0 1 1 0 3.2a1.6 1.6 0 1 1 0 -3.2",true)
    val Home=glyph("Home","M3 10 L10.7 3.5 Q12 2.4 13.3 3.5 L21 10 V19 Q21 21 19 21 H15 V14 H9 V21 H5 Q3 21 3 19 Z")
    val LibraryMusic=glyph("Library","M4 5 V20 M9 4 V20 M14 5 L17 4 L21 19 L18 20 Z")
    val QueueMusic=glyph("Lists","M3 5 H20 M3 11 H12 M3 17 H8 M17 18 V10 L21 9 M17 18 A3 2.4 0 1 1 11 18 A3 2.4 0 1 1 17 18")
    val Settings=glyph("Settings","M10 2 H14 L14.7 4.5 L17 5.5 L19.4 4.8 L21.5 8.3 L19.6 10.1 V13.9 L21.5 15.7 L19.4 19.2 L17 18.5 L14.7 19.5 L14 22 H10 L9.3 19.5 L7 18.5 L4.6 19.2 L2.5 15.7 L4.4 13.9 V10.1 L2.5 8.3 L4.6 4.8 L7 5.5 L9.3 4.5 Z M15.5 12 A3.5 3.5 0 1 1 8.5 12 A3.5 3.5 0 1 1 15.5 12")
    val DoubleNote=glyph("DoubleNote","M7 6 Q7 4.8 8.2 4.6 L19.7 2.4 Q21 2.2 21 3.5 V16.2 C21 20.8 13.3 21.3 13.3 17.5 C13.3 15.4 15.6 14.3 19 14.3 V7.5 L9 9.4 V18.2 C9 22.8 1.3 23.3 1.3 19.5 C1.3 17.4 3.6 16.3 7 16.3 Z",true)
    val MusicNote=glyph("Music","M10 15 V5 Q10 4 11 3.8 L19 2 V7 L12.5 8.4 V17 Q12.5 21.5 7 21.5 C1 21.5 2 14 10 15 Z",true)
    private const val heartPath="M12 21 C10 19 2 14 2 8.5 C2 3 8.5 1 12 6 C15.5 1 22 3 22 8.5 C22 14 14 19 12 21 Z"
    val Heart=glyph("Heart",heartPath)
    val HeartFill=glyph("HeartFill",heartPath,true)
    val GraphicEq=glyph("Wave","M3 10 V14 M7.5 6 V18 M12 3 V21 M16.5 8 V16 M21 10 V14")
    val BarChart=glyph("Stats","M5 20 V12 H9 V20 Z M10.5 20 V6 H14.5 V20 Z M16 20 V9 H20 V20 Z")
    val Search=glyph("Search","M17 10 A7 7 0 1 1 3 10 A7 7 0 1 1 17 10 M15 15 L21 21")
    val Close=glyph("Close","M6 6 L18 18 M6 18 L18 6")
    val Check=glyph("Check","M4 12 L9 17 L20 6")
    val Add=glyph("Add","M5 12 H19 M12 5 V19")
    val AddCircleOutline=glyph("AddCircle",ring+"M8 12 H16 M12 8 V16")
    val RemoveCircleOutline=glyph("Remove",ring+"M8 12 H16")
    val ArrowBack=glyph("Back","M15 4 L7 12 L15 20")
    val KeyboardArrowDown=glyph("Down","M5 9 L12 16 L19 9")
    val Refresh=glyph("Refresh","M20 5 V10 H15 M20 10 A8.5 8.5 0 1 0 20 15")
    val DeleteOutline=glyph("Delete","M3.5 6 H20.5 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17")
    val Shuffle=glyph("Shuffle","M3 6 H5 Q8 6 10 9 M14 15 Q16 18 18 18 H21 L18 15 M21 18 L18 21 M3 18 H5 C11 18 12 6 18 6 H21 L18 3 M21 6 L18 9")
    val Repeat=glyph("Repeat",repeatPath)
    val RepeatOne=glyph("RepeatOne",repeatPath+" M10 11 L12 9.5 V14.5")
    val PlayArrow=glyph("Play","M5 4 Q5 1.8 7 3 L21 11 Q22.5 12 21 13 L7 21 Q5 22.2 5 20 Z",true)
    val Pause=glyph("Pause","M5 4 Q5 3 6 3 H9 Q10 3 10 4 V20 Q10 21 9 21 H6 Q5 21 5 20 Z M14 4 Q14 3 15 3 H18 Q19 3 19 4 V20 Q19 21 18 21 H15 Q14 21 14 20 Z",true)
    val SkipNext=glyph("Next","M3 5 Q3 3.5 4.5 4.5 L15 11 Q16.5 12 15 13 L4.5 19.5 Q3 20.5 3 19 Z M17 4 H20 V20 H17 Z",true)
    val SkipPrevious=glyph("Previous","M21 5 Q21 3.5 19.5 4.5 L9 11 Q7.5 12 9 13 L19.5 19.5 Q21 20.5 21 19 Z M7 4 H4 V20 H7 Z",true)
}
