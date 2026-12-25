package music.phase

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LAUNCH_PREFS="launch_theme"
private const val LAUNCH_THEME_KEY="theme"

internal fun launchThemeStyle(theme:Int)=when(theme){
    1->R.style.PhaseLaunchLight
    2->R.style.PhaseLaunchDark
    3->R.style.PhaseLaunchOled
    else->R.style.PhaseLaunch
}

internal fun launchThemeColor(theme:Int)=when(theme){
    1->R.color.launch_light
    2->R.color.launch_dark
    3->R.color.launch_oled
    else->R.color.launch_background
}

internal fun readLaunchTheme(context:Context):Int=
    context.getSharedPreferences(LAUNCH_PREFS,Context.MODE_PRIVATE)
        .getInt(LAUNCH_THEME_KEY,0).coerceIn(0,3)

internal fun syncLaunchTheme(activity:Activity,theme:Int){
    val mode=theme.coerceIn(0,3)
    val prefs=activity.getSharedPreferences(LAUNCH_PREFS,Context.MODE_PRIVATE)
    val hadSaved=prefs.contains(LAUNCH_THEME_KEY)
    val prevMode=prefs.getInt(LAUNCH_THEME_KEY,-1)
    if(hadSaved && prevMode==mode)return
    prefs.edit().putInt(LAUNCH_THEME_KEY,mode).apply()
    if(Build.VERSION.SDK_INT>=33){
        val resId=when(mode){
            1->R.style.PhaseLaunchLight
            2->R.style.PhaseLaunchDark
            3->R.style.PhaseLaunchOled
            else->Resources.ID_NULL
        }
        activity.splashScreen.setSplashScreenTheme(resId)
    }else if(Build.VERSION.SDK_INT>=31){
        val night=when(mode){
            1->UiModeManager.MODE_NIGHT_NO
            2,3->UiModeManager.MODE_NIGHT_YES
            else->UiModeManager.MODE_NIGHT_AUTO
        }
        val prevNight=when(prevMode){
            1->UiModeManager.MODE_NIGHT_NO
            2,3->UiModeManager.MODE_NIGHT_YES
            else->UiModeManager.MODE_NIGHT_AUTO
        }
        if(!hadSaved || prevNight!=night){
            activity.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(night)
        }
    }
}

@RequiresApi(31)
internal fun Main.finishPulse(){
    splashScreen.setOnExitAnimationListener{it.remove()}
}

// Entrada continua: la marca se asienta y da paso a la interfaz sobre el mismo fondo.
@Composable
internal fun LaunchReveal(animate:Boolean,bg:Color,ink:Color,content:@Composable ()->Unit){
    val entry=remember{Animatable(if(animate)0f else 1f)}
    val mark=remember{Animatable(if(animate)0f else 1f)}
    var markVisible by remember{mutableStateOf(animate)}
    var animated by remember{mutableStateOf(animate)}
    LaunchedEffect(Unit){
        if(!animate)return@LaunchedEffect
        coroutineScope{
            launch{
                mark.animateTo(1f,tween(300,easing=FastOutSlowInEasing))
            }
            launch{
                delay(90)
                entry.animateTo(1f,tween(330,easing=CubicBezierEasing(.22f,.65f,.28f,1f)))
            }
        }
        markVisible=false
        animated=false
    }
    Box(Modifier.fillMaxSize().background(bg)){
        Box(Modifier.fillMaxSize().then(
            if(animated) Modifier.graphicsLayer{
                alpha=entry.value
                translationY=(1f-entry.value)*14.dp.toPx()
            } else Modifier
        )){content()}
        if(markVisible){
            Box(Modifier.fillMaxSize().graphicsLayer{alpha=1f-entry.value}.background(bg),
                contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.pulse),null,
                    Modifier.size(176.dp).graphicsLayer{
                        val value=mark.value
                        val scale=.93f+.07f*value
                        scaleX=scale
                        scaleY=scale
                        alpha=value
                    },tint=ink)
            }
        }
    }
}
