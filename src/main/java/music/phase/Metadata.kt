package music.phase

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore.Audio.Media
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private data class FileInfo(
    val mime:String?,val codec:String?,val hz:Int?,val bitrate:Long?,val channels:Int?,
    val durationUs:Long,val bytes:Long?,val added:Long,val filename:String?,val folder:String?,
    val resolution:String?,val albumArtist:String?,val genre:String?,val track:Int?,val disc:Int?
){
    val path get()=filename?.let{file->folder?.let{it.trimEnd('/')+"/"+file}}
    private fun codecName():String?{
        val ext=filename?.substringAfterLast('.', "")?.lowercase()
        return when((codec?:mime)?.substringBefore(';')?.lowercase()){
            "audio/mpeg","audio/mp3"->"MP3"
            "audio/flac","audio/x-flac"->"FLAC"
            "audio/aac","audio/aac-adts","audio/mp4a-latm"->if(ext=="m4a" || mime=="audio/mp4")"AAC / M4A" else "AAC"
            "audio/alac","audio/x-alac"->"ALAC"
            "audio/wav","audio/x-wav","audio/wave"->"WAV"
            "audio/raw"->if(ext=="wav" || mime?.contains("wav")==true)"WAV" else "PCM"
            "audio/opus"->"Opus"
            "audio/vorbis"->"Ogg Vorbis"
            "audio/ogg"->if(ext=="opus")"Opus" else "Ogg"
            "audio/mp4","audio/x-m4a"->"M4A"
            "audio/ac3"->"AC-3"
            "audio/eac3"->"E-AC-3"
            else->null
        }
    }
    fun details():List<Pair<Int,String>>{
        val seconds=durationUs.coerceAtLeast(0L)/1_000_000L
        val time=if(seconds>=3600)String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
            else String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
        val rate=hz?.let{java.math.BigDecimal.valueOf(it.toLong(),3).stripTrailingZeros()
            .toPlainString().replace('.',',')+" kHz"}
        return listOf(
            R.string.metadata_codec to codecName(),R.string.metadata_mime to (mime?:codec),
            R.string.metadata_frequency to rate,
            R.string.metadata_bitrate to bitrate?.let{"${(it+500)/1000} kbps"},
            R.string.metadata_channels to channels?.toString(),R.string.metadata_duration to time,
            R.string.metadata_size to bytes?.let{"%.2f MB".format(it/1_000_000.0)},
            R.string.metadata_date_added to added.takeIf{it>0}?.let{DateFormat.getDateTimeInstance().format(Date(it*1000))},
            R.string.metadata_file to filename,R.string.metadata_relative_folder to folder,
            R.string.metadata_artwork to resolution
        ).map{it.first to (it.second?:"—")}
    }
}

// Read only. Some providers expose just a subset of columns or embedded tags.
private fun inspect(app:Context,song:Song):FileInfo{
    val uri=Uri.parse(song.id)
    val resolver=app.contentResolver
    var filename:String?=null
    var folder:String?=null
    var bytes:Long?=null
    var added=song.dateAdded
    var mime=runCatching{resolver.getType(uri)}.getOrNull()
    var codec:String?=null
    var hz:Int?=null
    var bitrate:Long?=null
    var channels:Int?=null
    var duration=song.duration*1000L
    var resolution:String?=null
    var genre:String?=null
    var albumArtist:String?=null
    var track:Int?=null
    var disc:Int?=null
    val columns=arrayOf(Media.DISPLAY_NAME,Media.RELATIVE_PATH,Media.SIZE,Media.DATE_ADDED,Media.MIME_TYPE)
    try{
        resolver.query(uri,columns,null,null,null)?.use{c->
            if(c.moveToFirst()){
                filename=c.getString(0)
                folder=c.getString(1)
                if(!c.isNull(2))bytes=c.getLong(2)
                if(!c.isNull(3))added=c.getLong(3)
                mime=c.getString(4)?:mime
            }
        }
    }catch(_:Exception){ /* Continue with the content URI. */ }
    if(bytes==null)try{
        resolver.openAssetFileDescriptor(uri,"r")?.use{fd->bytes=fd.length.takeIf{it>=0}}
    }catch(_:Exception){}
    val retriever=MediaMetadataRetriever()
    try{
        retriever.setDataSource(app,uri)
        fun tag(key:Int)=retriever.extractMetadata(key)?.trim()?.takeIf{it.isNotBlank()}
        genre=tag(MediaMetadataRetriever.METADATA_KEY_GENRE)
        albumArtist=tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
        track=tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.substringBefore('/')?.toIntOrNull()
        disc=tag(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)?.substringBefore('/')?.toIntOrNull()
        mime=mime?:tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
        bitrate=tag(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.takeIf{it>0}
        tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf{it>0}?.let{duration=it*1000}
        retriever.embeddedPicture?.let{data->
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(data,0,data.size,bounds)
            if(bounds.outWidth>0&&bounds.outHeight>0)resolution="${bounds.outWidth} × ${bounds.outHeight} px"
        }
    }catch(_:Exception){ /* A missing tag must not prevent reading the audio stream. */ }
    finally{runCatching{retriever.release()}}
    if(resolution==null && song.album>0)try{
        val albumUri=Uri.parse("content://media/external/audio/albumart/${song.album}")
        resolver.openInputStream(albumUri)?.use{stream->
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeStream(stream,null,bounds)
            if(bounds.outWidth>0 && bounds.outHeight>0)resolution="${bounds.outWidth} × ${bounds.outHeight} px"
        }
    }catch(_:Exception){ /* No MediaStore artwork for this album. */ }
    val extractor=MediaExtractor()
    try{
        extractor.setDataSource(app,uri,null)
        for(i in 0 until extractor.trackCount){
            val format=extractor.getTrackFormat(i)
            val type=format.getString(MediaFormat.KEY_MIME)?:continue
            if(!type.startsWith("audio/"))continue
            codec=type
            fun number(key:String)=if(format.containsKey(key))format.getInteger(key).takeIf{it>0} else null
            hz=number(MediaFormat.KEY_SAMPLE_RATE)
            channels=number(MediaFormat.KEY_CHANNEL_COUNT)
            bitrate=number(MediaFormat.KEY_BIT_RATE)?.toLong()?:bitrate
            if(format.containsKey(MediaFormat.KEY_DURATION))
                format.getLong(MediaFormat.KEY_DURATION).takeIf{it>0}?.let{duration=it}
            break
        }
    }catch(_:Exception){}
    finally{extractor.release()}
    return FileInfo(mime,codec,hz,bitrate,channels,duration,bytes,added,filename,folder,
        resolution,albumArtist,genre,track,disc)
}

private val fields:List<Int> = listOf(
    R.string.album_order_title,R.string.album_order_artist,R.string.album,
    R.string.metadata_album_artist,R.string.metadata_track,R.string.metadata_disc,
    R.string.album_order_year,R.string.metadata_genre)
private fun Song.values(info:FileInfo)=listOf(title,artist,albumTitle,albumArtist?:info.albumArtist.orEmpty(),
    (trackNum.takeIf{it>0}?:info.track)?.toString().orEmpty(),
    (disc.takeIf{it>0}?:info.disc)?.toString().orEmpty(),year.takeIf{it>0}?.toString().orEmpty(),
    genre?:info.genre.orEmpty())

private fun changes(uri:String,original:List<String>,values:List<String>):MetadataOverride{
    fun text(i:Int)=values[i].trim().takeIf{it.isNotEmpty()&&it!=original[i]}
    return MetadataOverride(uri,text(0),text(1),text(2),text(3),text(4)?.toIntOrNull(),
        text(5)?.toIntOrNull(),text(6)?.toIntOrNull(),text(7))
}

private fun metadataDim(offset:Float)=.5f*(1f-offset.coerceIn(0f,1f))

// A full-window dialog keeps the scrollable body out of the sheet drag chain.
@Composable internal fun HeaderPanel(title:String,close:()->Unit,editing:Boolean=false,
    busy:Boolean=false,dirty:Boolean=false,cancel:()->Unit={},content:@Composable ColumnScope.(() -> Unit)->Unit){
    val scope=rememberCoroutineScope()
    val corners=remember{RoundedCornerShape(topStart=30.dp,topEnd=30.dp)}
    var height by remember{mutableIntStateOf(1)}
    var offset by remember{mutableFloatStateOf(1f)}
    var motion by remember{mutableStateOf<Job?>(null)}
    var closing by remember{mutableStateOf(false)}
    var discard by remember{mutableStateOf<Boolean?>(null)}
    fun settle(hide:Boolean,velocity:Float=0f){
        motion?.cancel()
        closing=hide
        motion=scope.launch{
            val spec:AnimationSpec<Float> = if(hide)
                tween((270*(1f-offset)).toInt().coerceIn(80,270),easing=FastOutSlowInEasing)
            else spring(1f,360f,visibilityThreshold=.0005f)
            animate(offset,if(hide)1f else 0f,initialVelocity=velocity.coerceIn(-4f,4f),
                animationSpec=spec){value,_->
                offset=value.coerceIn(0f,1f)
            }
            if(hide)close()
        }
    }
    fun leave(hide:Boolean){
        if(busy || closing)return
        if(dirty){
            settle(false)
            discard=hide
        }else if(hide)settle(true) else cancel()
    }
    LaunchedEffect(Unit){settle(false)}
    val requestClose by rememberUpdatedState({leave(true)})
    Dialog(onDismissRequest={leave(!editing)},properties=DialogProperties(
        usePlatformDefaultWidth=false,decorFitsSystemWindows=false,dismissOnClickOutside=false)){
        // The system dim outlives the sheet. Use the same offset for both movement and shade.
        val window=(LocalView.current.parent as DialogWindowProvider).window
        // This window belongs only to this dialog. Never re-enable dimming on dismissal.
        SideEffect{if(window.attributes.dimAmount!=0f)window.setDimAmount(0f)}
        Box(Modifier.fillMaxSize().drawBehind{
            drawRect(Color.Black,alpha=metadataDim(offset))
        }.statusBarsPadding().imePadding(),contentAlignment=Alignment.BottomCenter){
            Column(Modifier.widthIn(max=640.dp).fillMaxWidth().fillMaxHeight(.92f)
                .onSizeChanged{height=it.height.coerceAtLeast(1)}
                .graphicsLayer{
                    translationY=offset*size.height
                    clip=true
                    shape=corners
                }.background(colors.background)){
                Column(Modifier.fillMaxWidth().semantics{dismiss{requestClose();true}}
                    .pointerInput(busy,closing){
                        if(busy || closing)return@pointerInput
                        val tracker=VelocityTracker()
                        var lastMove=0L
                        var distance=0f
                        detectVerticalDragGestures(
                            onDragStart={motion?.cancel();tracker.resetTracking();distance=0f},
                            onDragCancel={settle(false)},
                            onDragEnd={
                                val speed=if(android.os.SystemClock.uptimeMillis()-lastMove>80L)0f else tracker.calculateVelocity().y
                                if(offset>=.25f || (offset*height>16.dp.toPx() && speed>1100.dp.toPx()))
                                    requestClose()
                                else settle(false,speed/height)
                            }
                        ){change,dy->
                            change.consume()
                            // The header moves with the finger, so its local position is not the travel.
                            distance+=dy
                            lastMove=change.uptimeMillis
                            tracker.addPosition(lastMove,Offset(0f,distance))
                            offset=(offset+dy/height).coerceIn(0f,1f)
                        }
                    }.padding(horizontal=16.dp,vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.size(36.dp,4.dp).background(muted.copy(alpha=.55f),CircleShape))
                    Spacer(Modifier.height(12.dp))
                    Crossfade(editing,animationSpec=tween(180),label="Cabecera de la hoja"){edit->
                        Text(if(edit)stringResource(R.string.edit_metadata) else title,
                            Modifier.fillMaxWidth(),style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                    }
                }
                HorizontalDivider(thickness=.5.dp,color=colors.outlineVariant)
                Feedback(LocalOptions.current[hapticKey]!=false){content{leave(false)}}
            }
        }
        discard?.let{hide->
            AlertDialog(onDismissRequest={discard=null},title={Text(stringResource(R.string.metadata_discard_title))},
                confirmButton={TextButton({discard=null;if(hide)settle(true) else cancel()}){Text(stringResource(R.string.metadata_discard_confirm))}},
                dismissButton={TextButton({discard=null}){Text(stringResource(R.string.metadata_keep_editing))}})
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MetadataSheet(song:Song,index:LibraryIndex,close:()->Unit){
    val app=LocalContext.current
    val scope=rememberCoroutineScope()
    var editing by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val data by produceState<Pair<Song,FileInfo>?>(null,song.id){
        try{
            value=withContext(Dispatchers.IO){
                val original=index.originals.firstOrNull{it.id==song.id}?:song
                original to inspect(app.applicationContext,original)
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){error=app.getString(R.string.metadata_read_error)}
    }
    fun save(edit:MetadataOverride?){
        if(busy)return
        busy=true
        scope.launch{
            try{
                if(edit==null || edit==MetadataOverride(song.id))Store.dao.restore(song.id)
                else Store.dao.saveEdit(edit)
                editing=false
                busy=false
                error=null
            }catch(e:CancellationException){throw e}
            catch(_:Exception){busy=false;error=app.getString(R.string.metadata_save_error)}
        }
    }
    fun copy(value:String){
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Phase",value))
        if(android.os.Build.VERSION.SDK_INT<33)Toast.makeText(app,app.getString(R.string.copied),Toast.LENGTH_SHORT).show()
    }
    @Composable fun footer(content:@Composable ColumnScope.()->Unit){
        Column(Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding().imePadding()
            .padding(bottom=12.dp)){
            HorizontalDivider(thickness=.5.dp,color=colors.outlineVariant)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
    val current=remember(data,song){data?.let{song.values(it.second)}.orEmpty()}
    var inputs by remember(song.id){mutableStateOf(emptyList<TextFieldState>())}
    val dirty by remember(editing,inputs,current){derivedStateOf{
        editing && inputs.indices.any{inputs[it].text.toString()!=current.getOrNull(it)}
    }}
    HeaderPanel(stringResource(R.string.info_metadata),close,editing,busy,dirty,{editing=false;error=null}){cancelEdit->
        error?.let{Text(it,Modifier.padding(horizontal=16.dp),color=colors.error)}
        val (original,info)=data?:run{
            if(error==null)LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))
            return@HeaderPanel
        }
        val base=remember(original,info){original.values(info)}
        val focus=LocalFocusManager.current
        LaunchedEffect(editing){if(!editing)focus.clearFocus()}
        AnimatedContent(editing,Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            transitionSpec={
                val push=targetState
                val spec=tween<androidx.compose.ui.unit.IntOffset>(380,easing=FastOutSlowInEasing)
                val enter=slideInHorizontally(spec){if(push)it else -it/4}
                val exit=slideOutHorizontally(spec){if(push)-it/4 else it}
                (enter togetherWith exit).apply{targetContentZIndex=if(push)1f else 0f}.using(null)
            },label="Editor de metadatos"){editor->
            Column(Modifier.fillMaxSize().background(colors.background).padding(horizontal=16.dp)){
                if(editor){
                    fun invalid(i:Int):Boolean{
                        if(i !in 4..6)return false
                        val value=inputs[i].text.toString()
                        if(value.isBlank() || value==current[i])return false
                        val limit=if(i==6)9999 else 999
                        return (value.toIntOrNull()?:0) !in 1..limit
                    }
                    @Composable fun field(i:Int,modifier:Modifier){
                        OutlinedTextField(state=inputs[i],modifier=modifier,
                            labelPosition=TextFieldLabelPosition.Cutout(true),
                            shape=RoundedCornerShape(14.dp),label={Text(stringResource(fields[i]),maxLines=1)},
                            textStyle=if(i in 4..6)MaterialTheme.typography.bodyLarge.copy(
                                fontFeatureSettings="tnum",textAlign=TextAlign.Center) else MaterialTheme.typography.bodyLarge,
                            colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=colors.onSurface.copy(.32f),
                                unfocusedLabelColor=muted),
                            lineLimits=TextFieldLineLimits.SingleLine,isError=invalid(i),enabled=editing&&!busy,
                            keyboardOptions=KeyboardOptions(keyboardType=if(i in 4..6)KeyboardType.Number else KeyboardType.Text))
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=16.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Text(stringResource(R.string.metadata_edit_hint),
                            color=muted,style=MaterialTheme.typography.bodyMedium)
                        for(i in 0..3)field(i,Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            for(i in 4..6)field(i,Modifier.weight(1f))
                        }
                        field(7,Modifier.fillMaxWidth())
                    }
                    footer{
                        if(song.id in index.overrides){
                            TextButton({save(null)},Modifier.fillMaxWidth(),enabled=editing&&!busy){Text(stringResource(R.string.metadata_restore_original))}
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            FilledTonalButton(cancelEdit,Modifier.weight(1f),enabled=editing&&!busy){Text(stringResource(R.string.cancel))}
                            Button({save(changes(song.id,base,inputs.map{it.text.toString()}))},
                                Modifier.weight(1f),enabled=editing&&!busy&&(4..6).none{invalid(it)}){Text(stringResource(R.string.save))}
                        }
                    }
                }else{
                    val rows=remember(current,info){fields.zip(current.map{it.ifBlank{"—"}})+info.details()}
                    val rowLabels=ArrayList<String>(rows.size)
                    for((labelRes,_) in rows)rowLabels.add(stringResource(labelRes))
                    val audioLabel=stringResource(R.string.metadata_audio)
                    val fileLabel=stringResource(R.string.metadata_file)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical=16.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Art(song.id,Modifier.size(56.dp))
                            Column(Modifier.weight(1f)){
                                Text(displayTitle(song.title),style=MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(displayArtist(song.artist),style=MaterialTheme.typography.bodyMedium,color=colors.secondary)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        rows.drop(2).forEachIndexed{index,(labelRes,text)->
                            val label=rowLabels[index+2]
                            if(labelRes==R.string.metadata_codec || labelRes==R.string.metadata_size){
                                Spacer(Modifier.height(12.dp))
                                HorizontalDivider(thickness=.5.dp,color=colors.outlineVariant)
                                Text(if(labelRes==R.string.metadata_codec)audioLabel else fileLabel,
                                    Modifier.padding(top=16.dp,bottom=8.dp),style=MaterialTheme.typography.titleMedium)
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical=8.dp),
                                horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Text(label,Modifier.weight(.4f),color=muted,style=MaterialTheme.typography.bodyMedium)
                                Text(text,Modifier.weight(.6f),textAlign=TextAlign.End,
                                    style=MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings="tnum"))
                            }
                        }
                    }
                    val copyText=buildString{
                        rows.forEachIndexed{i,(_,value)->
                            if(i>0)append('\n')
                            append(rowLabels[i]).append(": ").append(value)
                        }
                    }
                    footer{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            @Composable fun action(label:String,run:()->Unit){
                                FilledTonalButton(run,Modifier.weight(1f),contentPadding=PaddingValues(horizontal=4.dp)){
                                    Text(label,maxLines=1,style=MaterialTheme.typography.labelMedium)
                                }
                            }
                            action(stringResource(R.string.copy)){copy(copyText)}
                            action(stringResource(R.string.metadata_path)){copy(info.path?:song.id)}
                            action(stringResource(R.string.share)){
                                try{
                                    val uri=Uri.parse(song.id)
                                    val send=Intent(Intent.ACTION_SEND).apply{
                                        type=info.mime?:"audio/*"
                                        putExtra(Intent.EXTRA_STREAM,uri)
                                        clipData=ClipData.newRawUri(song.title,uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    app.startActivity(Intent.createChooser(send,app.getString(R.string.share_file)))
                                }
                                catch(_:Exception){error=app.getString(R.string.metadata_share_error)}
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Button({inputs=current.map{TextFieldState(it)};editing=true},Modifier.fillMaxWidth(),enabled=!editing){Text(stringResource(R.string.edit_metadata))}
                    }
                }
            }
        }
    }
}
