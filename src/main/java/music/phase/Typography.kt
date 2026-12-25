package music.phase

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(weight:FontWeight)=Font(R.font.inter,weight,
    variationSettings=FontVariation.Settings(FontVariation.weight(weight.weight)))

private val Inter=FontFamily(inter(FontWeight.Normal),inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),inter(FontWeight.Bold))

private fun type(size:Int,height:Int,weight:FontWeight,tracking:Float=0f)=TextStyle(
    fontFamily=Inter,fontSize=size.sp,lineHeight=height.sp,
    fontWeight=weight,letterSpacing=tracking.sp)

internal val PhaseType=Typography(
    headlineLarge=type(32,40,FontWeight.Bold,-1f),
    headlineMedium=type(26,32,FontWeight.Bold,-.45f),
    headlineSmall=type(22,28,FontWeight.SemiBold,-.3f),
    titleLarge=type(20,26,FontWeight.SemiBold,-.4f),
    titleMedium=type(17,22,FontWeight.SemiBold,-.2f),
    titleSmall=type(14,19,FontWeight.SemiBold),
    bodyLarge=type(16,21,FontWeight.Normal,-.08f),
    bodyMedium=type(14,19,FontWeight.Normal),
    bodySmall=type(12,16,FontWeight.Normal,.08f),
    labelLarge=type(14,18,FontWeight.SemiBold),
    labelMedium=type(13,17,FontWeight.Medium,.08f),
    labelSmall=type(11,15,FontWeight.SemiBold,.12f)
)
internal val TimeStyle=PhaseType.labelMedium.copy(fontFeatureSettings="tnum")
