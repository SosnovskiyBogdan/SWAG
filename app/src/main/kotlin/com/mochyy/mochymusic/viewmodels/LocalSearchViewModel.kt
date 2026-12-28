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

    private class Indexed(val id: String, val title: String, val credits: String) {
        val foldedTitle = title.foldMusic()
        val foldedArtist = credits.foldMusic()
    }
    private val index = database.librarySearchRows().map { rows ->
        rows.map { Indexed(it.id, it.title.searchKey(), it.credits.orEmpty().searchKey()) }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val artists = database.searchArtists("").stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun artistResults(text: String, limit: Int = Int.MAX_VALUE) = artists.map { rows ->
        val needle = MusicNeedle(text)
        rows.mapNotNull {
            val rank = needle.rank(it.title.searchKey(), it.title.foldMusic())
            if (rank < 4) it to rank else null
        }
            .sortedBy { it.second }.take(limit).map { it.first }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    private val db = database
    private fun songResults(text: String, limit: Int = Int.MAX_VALUE) =
        combine(index, db.searchSongs(text, limit)) { rows, direct ->
            val key = text.searchKey()
            val needle = MusicNeedle(key)
            val buckets = Array(4) { ArrayList<String>() }
            for (row in rows) {
                val rank = minOf(needle.rank(row.title, row.foldedTitle), needle.rank(row.credits, row.foldedArtist))
                if (rank < 4) buckets[rank].add(row.id)
            }
            val ids = buckets.flatMap { it }.take(limit)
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
                kotlinx.coroutines.delay(120L)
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
            SharingStarted.WhileSubscribed(5000),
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
