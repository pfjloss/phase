package music.phase

import android.content.Context
import android.content.ContentUris
import android.provider.MediaStore.Audio.Media
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.annotation.StringRes
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.Locale
import java.text.Collator
import android.os.Build

val Context.preferences by preferencesDataStore("settings")
val themeKey = intPreferencesKey("theme")
private val imported = booleanPreferencesKey("imported02")

@Entity
data class Shelf(@PrimaryKey val name:String,val tracks:String="") {
    fun ids()=tracks.lines().filter(String::isNotBlank)
    fun with(ids:Collection<String>)=copy(tracks=ids.distinct().joinToString("\n"))
}
@Entity
data class Listen(@PrimaryKey val uri:String,val stamp:Long)
@Entity
data class MetadataOverride(
    @PrimaryKey val uri:String,
    val title:String?=null,val artist:String?=null,val album:String?=null,val albumArtist:String?=null,
    val track:Int?=null,val disc:Int?=null,val year:Int?=null,val genre:String?=null
){
    fun applyTo(s:Song):Song{
        require(uri==s.id)
        // Keep the MediaStore album ID for artwork. A retagged track gets a local grouping key.
        val group=if(album==null && albumArtist==null)s.album
            else -(uri.substringAfterLast('/').toLongOrNull()?:uri.hashCode().toLong().and(0xffffffffL))-1
        return s.copy(title=title?:s.title,artist=artist?:s.artist,albumTitle=album?:s.albumTitle,
            albumArtist=albumArtist?:s.albumArtist,track=(disc?:s.disc)*1000+(track?:s.trackNum),
            year=year?:s.year,genre=genre?:s.genre,albumKey=group)
    }
}

internal val migration1To2=object:Migration(1,2){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("""CREATE TABLE IF NOT EXISTS MetadataOverride (
            uri TEXT NOT NULL PRIMARY KEY, title TEXT, artist TEXT, album TEXT, albumArtist TEXT,
            track INTEGER, disc INTEGER, year INTEGER, genre TEXT)""")
    }
}

@Dao
interface Library {
    @Query("SELECT * FROM MetadataOverride") fun edits():Flow<List<MetadataOverride>>
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun saveEdit(edit:MetadataOverride)
    @Query("DELETE FROM MetadataOverride WHERE uri=:uri") suspend fun restore(uri:String)
    @Query("SELECT * FROM Shelf ORDER BY name COLLATE NOCASE") fun lists():Flow<List<Shelf>>
    @Query("SELECT uri FROM Listen ORDER BY stamp DESC LIMIT 50") fun history():Flow<List<String>>
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(s:Shelf)
    @Delete suspend fun remove(s:Shelf)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun heard(l:Listen)
    @Query("DELETE FROM Listen WHERE uri NOT IN (SELECT uri FROM Listen ORDER BY stamp DESC LIMIT 50)") suspend fun trim()
}
@Database(entities=[Shelf::class,Listen::class,MetadataOverride::class],version=2,exportSchema=false)
abstract class Catalog:RoomDatabase(){abstract fun library():Library}

data class Song(val id:String,val title:String,val artist:String,val flac:Boolean,val album:Long,
                val albumTitle:String,val albumArtist:String?,val track:Int,val year:Int,
                val duration:Long,val dateAdded:Long,val genre:String?=null,val albumKey:Long=album){
    val disc=track/1000
    val trackNum=track%1000
    val key="$title $artist".lowercase(Locale.ROOT)
}
data class Album(val albumId:Long,val title:String,val artist:String,val tracks:List<Song>){
    val visible=title.trim().lowercase(Locale.ROOT) !in setOf(
        "download","downloads","descarga","descargas","music","música","musica","audio",
        "bluetooth","whatsapp audio","telegram audio","álbum desconocido","unknown album")
    val added=tracks.maxOf{it.dateAdded}
    val year=tracks.firstOrNull{it.year>0}?.year?:0
    val duration=tracks.sumOf{it.duration}
    val discs=tracks.groupBy{it.disc.coerceAtLeast(1)}
    val flac=tracks.all{it.flac}
}
data class Artist(val name:String,val albums:List<Album>,val tracks:List<Song>)
enum class AlbumOrder(@StringRes val labelRes:Int){
    Recent(R.string.album_order_recent),
    Title(R.string.album_order_title),
    Artist(R.string.album_order_artist),
    Year(R.string.album_order_year)
}

// Built once on the scanner thread. Artists can share the same album object.
class LibraryIndex private constructor(
    val originals:List<Song>,val overrides:Map<String,MetadataOverride>,val songs:List<Song>,
    previous:LibraryIndex?,changed:Song?
){
    constructor(originals:List<Song>,edits:List<MetadataOverride> = emptyList()):
        this(originals,edits.associateBy{it.uri})
    private constructor(raw:List<Song>,edits:Map<String,MetadataOverride>):
        this(raw,edits,if(edits.isEmpty())raw else raw.map{edits[it.id]?.applyTo(it)?:it},null,null)

    // Preserve grouping and credits only when changing one unambiguous record.
    fun withEdits(edits:List<MetadataOverride>):LibraryIndex{
        val next=edits.associateBy{it.uri}
        if(next==overrides)return this
        val id=(overrides.keys+next.keys).filter{overrides[it]!=next[it]}.singleOrNull()
            ?:return LibraryIndex(originals,next)
        val i=originals.indexOfFirst{it.id==id}
        if(i<0)return LibraryIndex(originals,next)
        val old=songs[i]
        val song=next[id]?.applyTo(originals[i])?:originals[i]
        val album=albums.getValue(old.albumKey)
        if(old.albumKey!=song.albumKey || old.artist!=song.artist || old.albumArtist!=song.albumArtist ||
            old.albumTitle!=song.albumTitle || album.tracks.any{
                it.albumKey!=old.albumKey || it.albumTitle!=old.albumTitle ||
                    it.albumArtist!=old.albumArtist || it.artist!=old.artist
            })return LibraryIndex(originals,next)
        return LibraryIndex(originals,next,songs.toMutableList().apply{set(i,song)},this,song)
    }

    private val collator=Collator.getInstance().apply{strength=Collator.SECONDARY}
    private val trackOrder=compareBy<Song>({it.disc},{it.trackNum},{it.title})
    private fun normalized(text:String)=java.text.Normalizer.normalize(
        text.trim().lowercase(Locale.ROOT),java.text.Normalizer.Form.NFC)
    private fun groupAlbums()=songs.groupBy{it.albumKey}.map{(id,group)->
        val sorted=group.sortedWith(trackOrder)
        val artist=sorted.firstNotNullOfOrNull{it.albumArtist}
            ?: sorted.groupingBy{it.artist}.eachCount().maxBy{it.value}.key
        Album(id,sorted.first().albumTitle,artist,sorted)
    }.groupBy{normalized(it.title)}.values.let{titles->
        buildMap<Long,Album>{
            for(records in titles){
                val unknown="artista desconocido"
                val known=records.filter{normalized(it.artist)!=unknown}.groupBy{normalized(it.artist)}
                val uncredited=records.filter{normalized(it.artist)==unknown}
                if(known.size!=1 || !records.first().visible)uncredited.forEach{put(it.albumId,it)}
                for(group in known.values){
                    val first=group.minBy{if(it.albumId>=0)it.albumId else Long.MAX_VALUE}
                    if(!first.visible){
                        group.forEach{put(it.albumId,it)}
                        continue
                    }
                    val parts=if(known.size==1)group+uncredited else group
                    val merged=if(parts.size==1)first else first.copy(tracks=parts.flatMap{it.tracks}.sortedWith(trackOrder))
                    parts.forEach{put(it.albumId,merged)}
                }
            }
        }
    }
    private val titleOrder=compareBy<Album,String>(collator){it.title}
    private fun orderAlbums():Map<AlbumOrder,List<Album>>{
        val alphabetical=albums.values.distinctBy{it.albumId}.filter{it.visible}.sortedWith(titleOrder)
        return mapOf(
            AlbumOrder.Recent to alphabetical.sortedByDescending{it.added},
            AlbumOrder.Title to alphabetical,
            AlbumOrder.Artist to alphabetical.sortedWith(compareBy(collator){it.artist}),
            AlbumOrder.Year to alphabetical.sortedByDescending{it.year}
        )
    }
    private fun groupArtists():Map<String,Artist> {
        val credits=mutableMapOf<String,MutableList<Song>>()
        for(song in songs){
            val lead=albums.getValue(song.albumKey).artist
            credits.getOrPut(lead){mutableListOf()}.add(song)
            if(song.artist!=lead)credits.getOrPut(song.artist){mutableListOf()}.add(song)
        }
        return credits.keys.sortedWith(collator).associateWith{name->
            val tracks=credits.getValue(name)
            Artist(name,tracks.map{albums.getValue(it.albumKey)}.distinctBy{it.albumId}.filter{it.visible}.sortedByDescending{it.year},tracks)
        }
    }

    val albums:Map<Long,Album>
    val ordered:Map<AlbumOrder,List<Album>>
    val artists:Map<String,Artist>
    init{
        if(previous==null || changed==null){
            albums=groupAlbums()
            ordered=orderAlbums()
            artists=groupArtists()
        }else{
            val old=previous.albums.getValue(changed.albumKey)
            fun replace(tracks:List<Song>)=tracks.map{if(it.id==changed.id)changed else it}
            // Preserve scanner order for ties after editing a title or a track number.
            val album=old.copy(tracks=songs.filter{it.albumKey==changed.albumKey}.sortedWith(trackOrder))
            albums=previous.albums+(album.albumId to album)
            fun update(list:List<Album>)=list.map{if(it===old)album else it}
            // A new year or track order can change the album's first dated track.
            ordered=if(album.year!=old.year)orderAlbums() else previous.ordered.mapValues{update(it.value)}
            artists=previous.artists.toMutableMap().apply{
                for(name in setOf(album.artist,changed.artist)){
                    val artist=getValue(name)
                    val tracks=replace(artist.tracks)
                    val records=if(album.year==old.year)update(artist.albums) else
                        tracks.map{albums.getValue(it.albumKey)}.distinctBy{it.albumId}
                            .filter{it.visible}.sortedByDescending{it.year}
                    put(name,Artist(name,records,tracks))
                }
            }
        }
    }
}

object Store {
    val jobs=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    lateinit var db:Catalog
    val dao get()=db.library()
    lateinit var ready:Deferred<Unit>
    @Synchronized fun open(context:Context){
        if(::db.isInitialized)return
        val app=context.applicationContext
        db=Room.databaseBuilder(app,Catalog::class.java,"phase.db").addMigrations(migration1To2).build()
        ready=jobs.async {
            if(app.preferences.data.first()[imported]!=true){
                val old=app.getSharedPreferences("prefs",0)
                val lists=app.getSharedPreferences("lists",0).all
                db.withTransaction {
                    lists.forEach{(key,value)->if(value is String)dao.save(Shelf(key,value))}
                    val now=System.currentTimeMillis()
                    old.getString("history","").orEmpty().lines().filter{it.isNotBlank()}.take(50)
                        .forEachIndexed{i,id->dao.heard(Listen(id,now-i))}
                }
                app.preferences.edit{it[themeKey]=old.getInt("theme",0).coerceIn(0,3);it[imported]=true}
            }
        }
    }
    fun record(id:String)=jobs.launch {
        ready.await()
        db.withTransaction{dao.heard(Listen(id,System.currentTimeMillis()));dao.trim()}
    }
}
suspend fun scan(context:Context)=withContext(Dispatchers.IO){
    val uri=Media.EXTERNAL_CONTENT_URI
    val songs=ArrayList<Song>()
    val hasAlbumArtist=Build.VERSION.SDK_INT>=30
    val fields=buildList {
        addAll(listOf(Media._ID,Media.TITLE,Media.ARTIST,Media.ALBUM,Media.ALBUM_ID,
            Media.TRACK,Media.YEAR,Media.DURATION,Media.DATE_ADDED,Media.MIME_TYPE))
        if(Build.VERSION.SDK_INT>=30){add(Media.ALBUM_ARTIST);add(Media.GENRE)}
    }
    fun String?.known()=this?.replace("%20"," ")?.trim()?.takeUnless{it.isBlank()||it=="<unknown>"}
    context.contentResolver.query(uri,fields.toTypedArray(),
        "(${Media.IS_MUSIC}!=0 OR ${Media.MIME_TYPE} IN ('audio/flac','audio/x-flac'))",null,
        "${Media.TITLE} COLLATE NOCASE")?.use { c->
        while(c.moveToNext()){
            ensureActive()
            songs.add(Song(ContentUris.withAppendedId(uri,c.getLong(0)).toString(),
                c.getString(1).known()?:"Sin título",c.getString(2).known()?:"Artista desconocido",
                c.getString(9)?.endsWith("flac",true)==true,c.getLong(4),
                c.getString(3).known()?:"Álbum desconocido",if(hasAlbumArtist)c.getString(10).known() else null,
                c.getInt(5).coerceAtLeast(0),c.getInt(6),c.getLong(7).coerceAtLeast(0),c.getLong(8),
                if(hasAlbumArtist)c.getString(11).known() else null))
        }
    }
    songs.toList()
}
