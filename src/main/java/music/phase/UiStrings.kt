package music.phase

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
internal fun displayArtist(raw:String):String=when(raw){
    "Artista desconocido","artista desconocido"->stringResource(R.string.unknown_artist)
    else->raw
}

@Composable
internal fun displayAlbum(raw:String):String=when(raw){
    "Álbum desconocido","álbum desconocido"->stringResource(R.string.unknown_album)
    else->raw
}

@Composable
internal fun displayTitle(raw:String):String=
    if(raw=="Sin título")stringResource(R.string.untitled) else raw

@Composable
internal fun displayShelfName(raw:String):String=
    if(raw.equals("Favoritas",ignoreCase=true))stringResource(R.string.shelf_favorites) else raw

@Composable
internal fun displayPageName(route:String):String=when(route){
    "Inicio"->stringResource(R.string.page_home)
    "Historial"->stringResource(R.string.page_history)
    "Biblioteca"->stringResource(R.string.page_library)
    "Artistas"->stringResource(R.string.page_artists)
    "Álbumes recientes"->stringResource(R.string.page_recent_albums)
    "Álbumes"->stringResource(R.string.page_albums)
    "Canciones"->stringResource(R.string.page_songs)
    "Listas"->stringResource(R.string.page_lists)
    else->route
}
