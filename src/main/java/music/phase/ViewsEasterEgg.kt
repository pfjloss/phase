package music.phase

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val EASTER_EGG_PREFS = "phase_easter_eggs"
private const val VIEWS_EGG_SHOWN_KEY = "views_easter_egg_shown"
private val DRAKE_REGEX = Regex("\\bdrake\\b", RegexOption.IGNORE_CASE)
private val ALBUM_SUFFIX_REGEX = Regex("[\\(\\[][^\\)\\]]*[\\)\\]]")
private val TRACK_SUFFIX_REGEX = Regex("\\(\\s*feat\\..*?\\)|\\[[^\\]]*\\]|\\(\\s*bonus[^)]*\\)", RegexOption.IGNORE_CASE)
private val MULTI_SPACE_REGEX = Regex("\\s+")
private val VIEWS_TRACKS = setOf(
    "keep the family close", "9", "u with me?", "u with me", "feel no ways",
    "hype", "weston road flows", "redemption", "with you", "faithful",
    "still here", "controlla", "one dance", "grammys", "childs play",
    "child's play", "pop style", "too good", "summers over interlude",
    "summers over", "fire & desire", "fire and desire", "views", "hotline bling"
)

internal fun isDrakeViewsAlbum(album: Album): Boolean {
    val cleanTitle = album.title.trim().lowercase(Locale.ROOT)
        .replace(ALBUM_SUFFIX_REGEX, " ")
        .replace(MULTI_SPACE_REGEX, " ")
        .trim()
    if (cleanTitle != "views") return false

    val albumArtistRaw = (album.tracks.firstOrNull { !it.albumArtist.isNullOrBlank() }?.albumArtist
        ?: album.artist).trim()
    val isVarious = albumArtistRaw.isEmpty() ||
        albumArtistRaw.equals("various artists", ignoreCase = true)
    val artistMatch = if (!isVarious) {
        DRAKE_REGEX.containsMatchIn(albumArtistRaw)
    } else {
        val drakeCount = album.tracks.count { DRAKE_REGEX.containsMatchIn(it.artist) }
        album.tracks.isNotEmpty() && drakeCount * 2 >= album.tracks.size
    }
    if (!artistMatch) return false

    return album.tracks.any { track ->
        val cleanTrack = track.title.trim().lowercase(Locale.ROOT)
            .replace(TRACK_SUFFIX_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        cleanTrack in VIEWS_TRACKS
    }
}

internal fun shouldShowViewsEasterEgg(context: Context): Boolean =
    !context.getSharedPreferences(EASTER_EGG_PREFS, Context.MODE_PRIVATE)
        .getBoolean(VIEWS_EGG_SHOWN_KEY, false)

internal fun markViewsEasterEggShown(context: Context) {
    context.getSharedPreferences(EASTER_EGG_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(VIEWS_EGG_SHOWN_KEY, true).apply()
}

private data class SnowDot(val x: Float, val speed: Float, val offset: Float, val radius: Float, val alpha: Float)

private val snowDots = listOf(
    SnowDot(-0.42f, 1.0f, 0.05f, 1.5f, 0.28f),
    SnowDot(-0.24f, 0.78f, 0.42f, 1.1f, 0.22f),
    SnowDot(-0.08f, 1.15f, 0.71f, 1.3f, 0.24f),
    SnowDot(0.12f, 0.85f, 0.23f, 1.2f, 0.20f),
    SnowDot(0.28f, 0.96f, 0.64f, 1.4f, 0.26f),
    SnowDot(0.41f, 0.72f, 0.14f, 1.0f, 0.18f),
    SnowDot(-0.33f, 0.65f, 0.88f, 1.1f, 0.20f)
)

@Composable
internal fun ViewsEasterEggDialog(onDismiss: () -> Unit) {
    val dark = colors.background.luminance() < 0.5f
    val towerColor = if (dark) Color(0xFFC8D1DC) else Color(0xFF2B3440)
    val mistColor = if (dark) Color(0xFF9AA7B8) else Color(0xFF2B3440)
    val beaconColor = Color(0xFFC84B4B)
    val cardBg = if (dark) colors.background else Color.White
    val cardBorder = if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.09f)
    val shape = remember { RoundedCornerShape(28.dp) }

    val message = stringResource(R.string.views_egg_message)
    val drawProgress = remember { Animatable(0f) }
    val atmosphereProgress = remember { Animatable(0f) }
    val titleProgress = remember { Animatable(0f) }
    val typeProgress = remember { Animatable(0f) }
    val buttonProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val towerJob = launch {
            drawProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing)
            )
            atmosphereProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing)
            )
        }
        // Start title at ~55% of the 850 ms tower trace (~470 ms)
        delay(470L)
        titleProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
        )
        // Typewriter message reveal (~820 ms)
        typeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 820, easing = LinearEasing)
        )
        // Fade in button after message finishes (~250 ms)
        buttonProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
        )
        towerJob.join()
    }

    val infinite = rememberInfiniteTransition(label = "ViewsAtmosphere")
    val mistShift by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "MistShift"
    )
    val snowPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SnowPhase"
    )
    val beaconPulse by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "BeaconPulse"
    )

    val towerPath = remember { Path() }
    val basePath = remember { Path() }
    val segmentCache = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    val typedCount = (message.length * typeProgress.value).toInt().coerceIn(0, message.length)
    val visibleMessage = message.substring(0, typedCount)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 336.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(cardBg)
                .border(1.dp, cardBorder, shape)
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        Modifier
                            .width(160.dp)
                            .height(220.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val cx = w / 2f
                        val baseY = h * 0.94f
                        val podY = h * 0.32f       // ~68% height from bottom
                        val skyPodY = h * 0.23f    // ~77% height from bottom
                        val tipY = h * 0.06f       // ~94% height from bottom
                        val atmo = atmosphereProgress.value

                        // (a) Subtle mist curves drifting symmetrically behind Main Pod
                        if (atmo > 0.01f) {
                            val mistAlpha1 = atmo * (if (dark) 0.16f else 0.12f)
                            val mistAlpha2 = atmo * (if (dark) 0.11f else 0.08f)
                            val dx1 = mistShift * w * 0.08f
                            val dx2 = -mistShift * w * 0.06f
                            val mist1 = Path().apply {
                                moveTo(cx - w * 0.46f + dx1, podY - h * 0.03f)
                                cubicTo(
                                    cx - w * 0.18f + dx1, podY - h * 0.09f,
                                    cx + w * 0.18f + dx1, podY + h * 0.03f,
                                    cx + w * 0.46f + dx1, podY - h * 0.02f
                                )
                            }
                            val mist2 = Path().apply {
                                moveTo(cx - w * 0.42f + dx2, podY + h * 0.05f)
                                cubicTo(
                                    cx - w * 0.14f + dx2, podY + h * 0.01f,
                                    cx + w * 0.18f + dx2, podY + h * 0.09f,
                                    cx + w * 0.42f + dx2, podY + h * 0.04f
                                )
                            }
                            drawPath(
                                mist1,
                                color = mistColor.copy(alpha = mistAlpha1),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawPath(
                                mist2,
                                color = mistColor.copy(alpha = mistAlpha2),
                                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                            )

                            // Subtle falling snow particles
                            for (dot in snowDots) {
                                val py = ((snowPhase * dot.speed + dot.offset) % 1f) * h
                                val fadeEdge = (1f - kotlin.math.abs(py / h - 0.5f) * 2f).coerceIn(0f, 1f)
                                drawCircle(
                                    color = mistColor.copy(alpha = dot.alpha * atmo * fadeEdge),
                                    radius = dot.radius.dp.toPx(),
                                    center = Offset(cx + w * dot.x, py)
                                )
                            }
                        }

                        // Build symmetrical CN Tower silhouette contour (100% cx ± dx)
                        val tower = towerPath.apply {
                            reset()
                            moveTo(cx - w * 0.22f, baseY)
                            quadraticTo(cx - w * 0.085f, baseY - h * 0.17f, cx - w * 0.040f, podY + h * 0.045f)
                            lineTo(cx - w * 0.145f, podY + h * 0.018f)
                            lineTo(cx - w * 0.150f, podY - h * 0.008f)
                            lineTo(cx - w * 0.105f, podY - h * 0.028f)
                            lineTo(cx - w * 0.032f, podY - h * 0.032f)
                            lineTo(cx - w * 0.026f, skyPodY + h * 0.022f)
                            lineTo(cx - w * 0.068f, skyPodY + h * 0.010f)
                            lineTo(cx - w * 0.068f, skyPodY - h * 0.010f)
                            lineTo(cx - w * 0.024f, skyPodY - h * 0.022f)
                            lineTo(cx - w * 0.010f, tipY + h * 0.045f)
                            lineTo(cx, tipY)
                            lineTo(cx + w * 0.010f, tipY + h * 0.045f)
                            lineTo(cx + w * 0.024f, skyPodY - h * 0.022f)
                            lineTo(cx + w * 0.068f, skyPodY - h * 0.010f)
                            lineTo(cx + w * 0.068f, skyPodY + h * 0.010f)
                            lineTo(cx + w * 0.026f, skyPodY + h * 0.022f)
                            lineTo(cx + w * 0.032f, podY - h * 0.032f)
                            lineTo(cx + w * 0.105f, podY - h * 0.028f)
                            lineTo(cx + w * 0.150f, podY - h * 0.008f)
                            lineTo(cx + w * 0.145f, podY + h * 0.018f)
                            lineTo(cx + w * 0.040f, podY + h * 0.045f)
                            quadraticTo(cx + w * 0.085f, baseY - h * 0.17f, cx + w * 0.22f, baseY)
                        }
                        val base = basePath.apply {
                            reset()
                            moveTo(cx - w * 0.34f, baseY)
                            lineTo(cx + w * 0.34f, baseY)
                        }

                        // Animate across both contours properly using accumulated length
                        pathMeasure.setPath(tower, false)
                        val towerLen = pathMeasure.length
                        pathMeasure.setPath(base, false)
                        val baseLen = pathMeasure.length
                        val targetLen = (towerLen + baseLen) * drawProgress.value
                        val stroke = Stroke(width = 1.65.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                        if (targetLen > 0f) {
                            pathMeasure.setPath(tower, false)
                            segmentCache.reset()
                            pathMeasure.getSegment(0f, targetLen.coerceAtMost(towerLen), segmentCache, true)
                            drawPath(segmentCache, color = towerColor, style = stroke)
                        }
                        if (targetLen > towerLen) {
                            pathMeasure.setPath(base, false)
                            segmentCache.reset()
                            pathMeasure.getSegment(0f, (targetLen - towerLen).coerceAtMost(baseLen), segmentCache, true)
                            drawPath(segmentCache, color = towerColor, style = stroke)
                        }

                        // Subtle pod detail lines + pulsing muted red beacon at antenna tip
                        if (atmo > 0.01f) {
                            val detailAlpha = atmo * 0.45f
                            drawLine(
                                towerColor.copy(alpha = detailAlpha),
                                Offset(cx - w * 0.146f, podY + h * 0.002f),
                                Offset(cx + w * 0.146f, podY + h * 0.002f),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawLine(
                                towerColor.copy(alpha = detailAlpha),
                                Offset(cx - w * 0.064f, skyPodY),
                                Offset(cx + w * 0.064f, skyPodY),
                                strokeWidth = 0.9.dp.toPx()
                            )
                            val dotAlpha = atmo * beaconPulse
                            drawCircle(
                                color = beaconColor.copy(alpha = dotAlpha * 0.28f),
                                radius = 6.dp.toPx(),
                                center = Offset(cx, tipY)
                            )
                            drawCircle(
                                color = beaconColor.copy(alpha = dotAlpha),
                                radius = 2.3.dp.toPx(),
                                center = Offset(cx, tipY)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // (b) Title with fade-in + slight upward motion + letterSpacing 6.sp -> 2.sp
                Text(
                    text = stringResource(R.string.views_egg_title),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = titleProgress.value
                            translationY = (1f - titleProgress.value) * 10.dp.toPx()
                        },
                    style = MaterialTheme.typography.headlineSmall.copy(
                        letterSpacing = (6f - 4f * titleProgress.value).sp
                    ),
                    color = colors.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(8.dp))

                // (c) Message with progressive typewriter effect and reserved height (no layout jumps)
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = message,
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(0f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = visibleMessage,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(18.dp))

                // (d) Dismiss button fading in smoothly after the message finishes
                TextButton(
                    onClick = onDismiss,
                    enabled = buttonProgress.value > 0.2f,
                    modifier = Modifier.graphicsLayer { alpha = buttonProgress.value }
                ) {
                    Text(
                        stringResource(R.string.views_egg_dismiss),
                        color = colors.onSurface
                    )
                }
            }
        }
    }
}
