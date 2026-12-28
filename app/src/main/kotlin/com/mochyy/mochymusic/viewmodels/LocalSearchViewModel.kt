// LocalSearchViewModel.kt

package com.mochyy.mochymusic.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.constants.HideVideoSongsKey
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.Album
import com.mochyy.mochymusic.db.entities.Artist
import com.mochyy.mochymusic.db.entities.LocalItem
import com.mochyy.mochymusic.db.entities.Playlist
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.utils.dataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LocalSearchViewModel
@Inject
constructor(
    @ApplicationContext context: Context,
    database: MusicDatabase,
) : ViewModel() {
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(LocalFilter.ALL)

    private val index = database.librarySearchRows().map { rows ->
        rows.map { Triple(it.id, it.title.searchKey(), it.credits.orEmpty().searchKey()) }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val artists = database.searchArtists("").stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun artistResults(text: String, limit: Int = Int.MAX_VALUE) = artists.map { rows ->
        val key = text.searchKey()
        rows.map { it to it.title.searchKey().searchRank(key) }.filter { it.second < 4 }
            .sortedBy { it.second }.take(limit).map { it.first }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    private val db = database
    private fun songResults(text: String, limit: Int = Int.MAX_VALUE) =
        combine(index, db.searchSongs(text, limit)) { rows, direct ->
            val key = text.searchKey()
            val ids = rows.map { (id, title, credits) -> id to minOf(title.searchRank(key), credits.searchRank(key)) }
                .filter { it.second < 4 }.sortedBy { it.second }.map { it.first }
            val lyrics = if (key.length >= 6 && ids.size < limit)
                db.lyricMatches(key, key.replaceFirstChar { it.uppercase() }, key.uppercase()) else emptyList()
            val ranked = (ids + direct.map { it.id } + lyrics).distinct().take(limit)
            val existing = direct.associateBy { it.id }
            val extra = ranked.filterNot { it in existing }.chunked(500).flatMap { db.getSongsByIds(it) }.associateBy { it.id }
            ranked.mapNotNull { existing[it] ?: extra[it] }
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    val result =
        combine(
            query,
            filter,
            context.dataStore.data.map { it[HideVideoSongsKey] ?: false }.distinctUntilChanged()
        ) { query, filter, hideVideoSongs ->
            Triple(query, filter, hideVideoSongs)
        }.flatMapLatest { (query, filter, hideVideoSongs) ->
            if (query.isBlank()) {
                flowOf(LocalSearchResult("", filter, emptyMap()))
            } else {
                when (filter) {
                    LocalFilter.ALL ->
                        combine(
                            songResults(query, PREVIEW_SIZE),
                            database.searchAlbums(query, PREVIEW_SIZE),
                            artistResults(query, PREVIEW_SIZE),
                            database.searchPlaylists(query, PREVIEW_SIZE),
                        ) { songs, albums, artists, playlists ->
                            val filteredSongs = if (hideVideoSongs) songs.filter { !it.song.isVideo } else songs
                            filteredSongs + albums + artists + playlists
                        }

                    LocalFilter.SONG -> songResults(query).map { songs ->
                        if (hideVideoSongs) songs.filter { !it.song.isVideo } else songs
                    }
                    LocalFilter.ALBUM -> database.searchAlbums(query)
                    LocalFilter.ARTIST -> artistResults(query)
                    LocalFilter.PLAYLIST -> database.searchPlaylists(query)
                }.map { list ->
                    LocalSearchResult(
                        query = query,
                        filter = filter,
                        map =
                        list.groupBy {
                            when (it) {
                                is Song -> LocalFilter.SONG
                                is Album -> LocalFilter.ALBUM
                                is Artist -> LocalFilter.ARTIST
                                is Playlist -> LocalFilter.PLAYLIST
                            }
                        },
                    )
                }
            }
        }.stateIn(
            viewModelScope,
            SharingStarted.Lazily,
            LocalSearchResult("", filter.value, emptyMap())
        )

    companion object {
        const val PREVIEW_SIZE = 3
    }
}

enum class LocalFilter {
    ALL,
    SONG,
    ALBUM,
    ARTIST,
    PLAYLIST,
}

data class LocalSearchResult(
    val query: String,
    val filter: LocalFilter,
    val map: Map<LocalFilter, List<LocalItem>>,
)
