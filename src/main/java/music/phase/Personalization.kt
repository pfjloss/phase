package music.phase

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.launch

internal val accentKey=intPreferencesKey("accent")
internal val hapticKey=booleanPreferencesKey("haptics")
internal val motionKey=intPreferencesKey("motion")
internal val launchKey=booleanPreferencesKey("launch_animation")
internal val languageKey=intPreferencesKey("language")
internal val LocalOptions=compositionLocalOf{emptyPreferences()}
internal val LocalLocaleFadeOut=compositionLocalOf<((()->Unit)->Unit)?>(defaultFactory={null})
private const val LOCALE_FADE_PREFS="phase_locale_fade"
private const val PENDING_LOCALE_FADE="pending_locale_fade"
internal fun consumePendingLocaleFade(context:android.content.Context):Boolean{
    val prefs=context.getSharedPreferences(LOCALE_FADE_PREFS,android.content.Context.MODE_PRIVATE)
    val pending=prefs.getBoolean(PENDING_LOCALE_FADE,false)
    if(pending)prefs.edit().remove(PENDING_LOCALE_FADE).commit()
    return pending
}
internal fun markPendingLocaleFade(context:android.content.Context){
    context.getSharedPreferences(LOCALE_FADE_PREFS,android.content.Context.MODE_PRIVATE)
        .edit().putBoolean(PENDING_LOCALE_FADE,true).commit()
}
private val accentNameRes=listOf(
    R.string.accent_monochrome,R.string.accent_blue,R.string.accent_green,
    R.string.accent_orange,R.string.accent_violet)
private val night=listOf(Color.White,Color(0xFF72B7FF),Color(0xFF62D9A2),Color(0xFFFFAC66),Color(0xFFC1A1FF))
private val day=listOf(Color(0xFF101012),Color(0xFF005CBF),Color(0xFF006845),Color(0xFFA44200),Color(0xFF7034B8))
internal fun accentColor(index:Int,dark:Boolean)=(if(dark)night else day)[index.coerceIn(accentNameRes.indices)]

internal val timerIcon=glyph("Timer","M12 4 A8 8 0 1 0 12 20 A8 8 0 1 0 12 4 M12 8 V12 L15 14 M9 1 H15")
private val themeIcon=glyph("Theme","M12 7 A5 5 0 1 0 12 17 A5 5 0 1 0 12 7 M12 1 V3 M12 21 V23 M4.22 4.22 L5.64 5.64 M18.36 18.36 L19.78 19.78 M1 12 H3 M21 12 H23 M4.22 19.78 L5.64 18.36 M18.36 5.64 L19.78 4.22")
private val accentIcon=glyph("Accent","M12 3 C9 7 6 10 6 14 A6 6 0 0 0 18 14 C18 10 15 7 12 3 Z")
private val hapticIcon=glyph("Vibration","M8 3 H16 V21 H8 Z M4.8 8 V16 M19.2 8 V16 M2.2 10.5 V13.5 M21.8 10.5 V13.5")
private val motionIcon=glyph("Motion","M17.7 7.7 A2.5 2.5 0 1 1 19.5 12 H2 M9.6 4.6 A2 2 0 1 1 11 8 H2 M12.6 19.4 A2 2 0 1 0 14 16 H2")
private val languageIcon=glyph("Language","M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 M3 12 H21 M12 3 C15 6 15 18 12 21 M12 3 C9 6 9 18 12 21")
private val languageOptions=listOf(
    "" to R.string.language_system,
    "en" to R.string.language_english,
    "es" to R.string.language_spanish)

@Composable internal fun SettingRow(icon:ImageVector,title:String,subtitle:String?=null,enabled:Boolean=true,
    modifier:Modifier=Modifier,trailing:@Composable ()->Unit={}){
    Row(modifier.fillMaxWidth().heightIn(min=62.dp).padding(horizontal=16.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null,Modifier.size(20.dp),if(enabled)muted else muted.copy(alpha=.45f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(title,style=MaterialTheme.typography.bodyLarge,
                color=if(enabled)colors.onSurface else muted.copy(alpha=.65f),maxLines=2,overflow=TextOverflow.Ellipsis)
            if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodyMedium,
                color=muted.copy(alpha=if(enabled).86f else .55f),maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        trailing()
    }
}

internal class PhaseMotion:MotionDurationScale{
    var system by mutableFloatStateOf(1f)
    var mode by mutableIntStateOf(0)
    override val scaleFactor get()=system*when(mode){1->.5f;2->0f;else->1f}
}

private object Silent:HapticFeedback{
    override fun performHapticFeedback(hapticFeedbackType:HapticFeedbackType){}
}

@Composable internal fun Feedback(enabled:Boolean,content:@Composable ()->Unit){
    val view=LocalView.current
    DisposableEffect(view,enabled){
        val original=view.isHapticFeedbackEnabled
        view.isHapticFeedbackEnabled=enabled && original
        onDispose{view.isHapticFeedbackEnabled=original}
    }
    CompositionLocalProvider(LocalHapticFeedback provides if(enabled)LocalHapticFeedback.current else Silent,
        content=content)
}

@Composable internal fun Personalization(timer:()->Unit){
    val prefs=LocalOptions.current
    val app=LocalContext.current.applicationContext
    fun <T> save(key:Preferences.Key<T>,value:T){
        Store.jobs.launch{app.preferences.edit{it[key]=value}}
    }
    val dark=colors.background.luminance()<.5f
    @Composable fun section(title:String,content:@Composable ColumnScope.()->Unit){
        val shape=remember{RoundedCornerShape(24.dp)}
        val surface=if(dark) Color.White.copy(alpha=.06f) else colors.onSurface.copy(alpha=.035f)
        val rim=if(dark) Color.White.copy(alpha=.11f) else colors.onSurface.copy(alpha=.08f)
        Column(Modifier.fillMaxWidth().padding(bottom=24.dp)){
            Text(title,Modifier.padding(start=16.dp,bottom=8.dp),
                style=MaterialTheme.typography.labelLarge,color=muted)
            Column(Modifier.fillMaxWidth().clip(shape).background(surface).border(1.dp,rim,shape),content=content)
        }
    }
    @Composable fun divider(){
        HorizontalDivider(Modifier.padding(start=50.dp,end=16.dp),thickness=.5.dp,
            color=colors.outlineVariant.copy(alpha=.6f))
    }
    @Composable fun toggle(title:String,subtitle:String,icon:ImageVector,key:Preferences.Key<Boolean>,enabled:Boolean=true){
        val checked=prefs[key]?:true
        val palette=SwitchDefaults.colors(
            checkedThumbColor=colors.onPrimary,checkedTrackColor=colors.primary,checkedBorderColor=Color.Transparent,
            uncheckedThumbColor=muted,uncheckedTrackColor=colors.onSurface.copy(alpha=.06f),
            uncheckedBorderColor=colors.onSurface.copy(alpha=.22f))
        SettingRow(icon,title,subtitle,enabled=enabled,
            modifier=Modifier.toggleable(checked,enabled=enabled,role=Role.Switch,onValueChange={save(key,it)}),
            trailing={Switch(checked,null,enabled=enabled,colors=palette)})
    }
    @Composable fun choice(title:String,icon:ImageVector,key:Preferences.Key<Int>,options:List<String>){
        var open by remember{mutableStateOf(false)}
        val selected=(prefs[key]?:0).coerceIn(options.indices)
        val turn by animateFloatAsState(if(open)180f else 0f,tween(180),label="Menú desplegable")
        BoxWithConstraints(Modifier.fillMaxWidth()){
            val menuWidth=maxWidth
            SettingRow(icon,title,subtitle=options[selected],modifier=Modifier.tactile{open=true},trailing={
                Icon(RIcons.KeyboardArrowDown,null,Modifier.size(18.dp).rotate(turn),muted)
            })
            PhaseDropdownMenu(open,{open=false},minWidth=menuWidth,maxWidth=menuWidth){
                options.forEachIndexed{i,label->
                    PhaseMenuItem(label,selected=selected==i){
                        save(key,i)
                        open=false
                    }
                }
            }
        }
    }
    val motion=prefs[motionKey]?:0
    val selectedAccent=(prefs[accentKey]?:0).coerceIn(accentNameRes.indices)
    val accentNames=ArrayList<String>(accentNameRes.size)
    for(res in accentNameRes)accentNames.add(stringResource(res))
    val localeManager=remember(app){if(Build.VERSION.SDK_INT>=33)app.getSystemService(LocaleManager::class.java) else null}
    var showLanguageDialog by remember{mutableStateOf(false)}
    val languageLabels=ArrayList<String>(languageOptions.size)
    for((_,res) in languageOptions)languageLabels.add(stringResource(res))
    val selectedLanguage=if(localeManager!=null){
        val locales=localeManager.applicationLocales
        val tag=if(locales.isEmpty)"" else locales.get(0).language
        languageOptions.indexOfFirst{it.first==tag}.takeIf{it>=0}?:0
    }else 0
    val fadeOut=LocalLocaleFadeOut.current
    fun selectLanguage(index:Int){
        val manager=localeManager?:return
        if(Build.VERSION.SDK_INT>=33){
            val tag=languageOptions[index].first
            val locales=manager.applicationLocales
            val unchanged=if(tag.isEmpty())locales.isEmpty else (!locales.isEmpty && locales.get(0).language==tag)
            if(unchanged)return
            val apply={
                markPendingLocaleFade(app)
                if(tag.isEmpty())manager.setApplicationLocales(LocaleList.getEmptyLocaleList())
                else manager.setApplicationLocales(LocaleList.forLanguageTags(tag))
            }
            if(fadeOut!=null)fadeOut(apply) else apply()
        }
    }
    Column(Modifier.widthIn(max=520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(top=16.dp,bottom=24.dp)){
        section(stringResource(R.string.personalization_playback)){
            TimerEntry(timer)
        }
        section(stringResource(R.string.personalization_appearance)){
            choice(stringResource(R.string.personalization_theme),themeIcon,themeKey,listOf(
                stringResource(R.string.theme_system),stringResource(R.string.theme_light),
                stringResource(R.string.theme_dark),stringResource(R.string.theme_oled)))
            divider()
            SettingRow(accentIcon,stringResource(R.string.personalization_accent_color),subtitle=accentNames[selectedAccent])
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                accentNames.forEachIndexed{i,name->
                    val active=selectedAccent==i
                    Box(Modifier.size(48.dp).clip(CircleShape).semantics{contentDescription=name}
                        .selectable(active,role=Role.RadioButton,onClick={save(accentKey,i)}),Alignment.Center){
                        Box(Modifier.size(42.dp).then(if(active)Modifier.border(1.5.dp,
                            colors.onSurface.copy(alpha=.5f),CircleShape) else Modifier),Alignment.Center){
                            Box(Modifier.size(32.dp).background(accentColor(i,dark),CircleShape)
                                .border(1.dp,colors.onSurface.copy(alpha=.12f),CircleShape),Alignment.Center){
                                if(active)Icon(RIcons.Check,null,Modifier.size(18.dp),colors.background)
                            }
                        }
                    }
                }
            }
            if(localeManager!=null){
                divider()
                SettingRow(languageIcon,stringResource(R.string.personalization_language),
                    subtitle=languageLabels[selectedLanguage],
                    modifier=Modifier.tactile{showLanguageDialog=true})
            }
        }
        section(stringResource(R.string.personalization_motion)){
            toggle(stringResource(R.string.personalization_haptic_title),stringResource(R.string.personalization_haptic_subtitle),hapticIcon,hapticKey)
            divider()
            choice(stringResource(R.string.personalization_animations),motionIcon,motionKey,listOf(
                stringResource(R.string.animations_full),stringResource(R.string.animations_reduced),
                stringResource(R.string.animations_disabled)))
            if(android.os.Build.VERSION.SDK_INT>=31){
                divider()
                toggle(stringResource(R.string.personalization_launch_animation),stringResource(R.string.personalization_launch_animation_subtitle),RIcons.Refresh,launchKey,enabled=motion!=2)
            }
        }
    }
    if(showLanguageDialog && localeManager!=null){
        AlertDialog(
            onDismissRequest={showLanguageDialog=false},
            title={Text(stringResource(R.string.personalization_language))},
            text={
                Column(Modifier.verticalScroll(rememberScrollState())){
                    languageLabels.forEachIndexed{i,label->
                        val active=i==selectedLanguage
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .selectable(active,role=Role.RadioButton,onClick={showLanguageDialog=false;selectLanguage(i)})
                            .padding(horizontal=8.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically){
                            RadioButton(selected=active,onClick=null)
                            Spacer(Modifier.width(12.dp))
                            Text(label,style=MaterialTheme.typography.bodyLarge,color=colors.onSurface)
                        }
                    }
                }
            },
            confirmButton={TextButton({showLanguageDialog=false}){Text(stringResource(R.string.cancel))}}
        )
    }
}
