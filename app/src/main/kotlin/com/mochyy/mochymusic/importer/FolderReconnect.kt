package com.mochyy.mochymusic.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.Song
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val storage = "com.android.externalstorage.documents"

internal fun reconnectRoot(song: Song): String? {
    val uri = song.song.localUri?.let { Uri.parse(it) } ?: return null
    if (uri.authority != storage) return null
    return LocalFolders.treeKey(uri)
}

internal data class FolderLink(val id: String, val source: String, val target: String, val folder: String)

internal data class FolderReconnect(val root: String, val tree: Uri, val links: List<FolderLink>) {
    suspend fun apply(context: Context, db: MusicDatabase): Boolean {
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        db.withTransaction {
            links.forEach { link ->
                check(reconnectLocalSong(link.id, link.source, link.target, link.folder) == 1)
            }
        }
        return runCatching { LocalFolders.replaceRoot(context, root, tree) }.isSuccess
    }
}

// Only filesystem-backed SAF trees expose stable relative paths. Never guess from a title alone.
internal suspend fun prepareReconnect(context: Context, root: String, tree: Uri, library: List<Song>): FolderReconnect? {
    if (tree.authority != storage) return null
    val target = LocalFolders.treeKey(tree) ?: return null
    val sourceRows = library.filter { reconnectRoot(it) == root }
    if (sourceRows.isEmpty()) return null
    val scan = LocalFolders.scan(context, tree)
    if (target !in scan.readTrees || scan.truncated) return null
    fun key(uri: Uri, parent: String): String? {
        val doc = LocalFolders.documentKey(uri) ?: return null
        val prefix = if (parent.endsWith(':')) parent else "$parent/"
        return doc.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }
    }
    val others = library.filter { reconnectRoot(it) != root }.mapNotNull { it.song.localUri }.toSet()
    val candidates = LocalFolders.onlyNew(context, scan.files, others).groupBy { key(it.uri, target) }
    val used = hashSetOf<String>()
    val links = sourceRows.map { row ->
        currentCoroutineContext().ensureActive()
        val source = row.song.localUri ?: return null
        val path = key(Uri.parse(source), root) ?: return null
        if (!used.add(path)) return null
        val uri = candidates[path]?.singleOrNull()?.uri ?: return null
        val metadata = extractAudioMetadata(context, uri)
        if (row.song.duration <= 0 || row.song.duration != metadata.durationSeconds ||
            !row.title.equals(metadata.title, ignoreCase = true)) return null
        val folder = localFolderOf(context, uri.toString()) ?: return null
        FolderLink(row.id, source, uri.toString(), folder)
    }
    return FolderReconnect(root, tree, links)
}
