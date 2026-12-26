package io.github.renicrevolution.driveby

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class HistoryDb(context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE recent (
            id INTEGER PRIMARY KEY AUTOINCREMENT, uri TEXT UNIQUE NOT NULL,
            name TEXT NOT NULL, size INTEGER, mime TEXT NOT NULL, folder INTEGER NOT NULL)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    fun read(folder: Boolean) = readableDatabase.query(
        "recent", arrayOf("uri","name","size","mime"), "folder=?",
        arrayOf(if (folder) "1" else "0"), null, null, "id DESC"
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(Entry(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getLong(2), c.getString(3)))
            }
        }
    }

    fun add(entries: List<Entry>, folder: Boolean) = with(writableDatabase) {
        beginTransaction()
        try {
            // Preserve the picker order within each batch. Re-selecting moves a URI to the front.
            for (item in entries.asReversed()) {
                val values = ContentValues().apply {
                    put("uri", item.uri)
                    put("name", item.name)
                    put("size", item.size)
                    put("mime", item.type)
                    put("folder", folder)
                }
                check(replaceOrThrow("recent", null, values) != -1L)
            }
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    fun remove(uri: String) = writableDatabase.delete("recent", "uri=?", arrayOf(uri))
}

private fun ContentResolver.describe(uri: Uri, folder: Boolean): Entry {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val document = if (folder) DocumentsContract.buildDocumentUriUsingTree(
        uri, DocumentsContract.getTreeDocumentId(uri)
    ) else uri
    val type = getType(document) ?: "*/*"
    query(document, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null).use { c ->
        check(c != null && c.moveToFirst())
        val size = if (c.isNull(1)) null else c.getLong(1).takeIf { it >= 0 }
        return Entry(uri.toString(), c.getString(0) ?: "—", size, type)
    }
}

data class LibraryState(
    val files: List<Entry> = emptyList(),
    val folders: List<Entry> = emptyList(),
    val selection: List<Entry> = emptyList(),
    val busy: Boolean = true
)

class Library(app: Application) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    private val db = HistoryDb(app)
    private val events = Channel<Int>(Channel.BUFFERED)
    val notices = events.receiveAsFlow()
    val state = MutableStateFlow(LibraryState())
    private val pendingShare = MutableStateFlow<List<Uri>>(emptyList())
    val sharedUris = pendingShare.asStateFlow()

    fun enqueueShare(uris: List<Uri>) {
        val content = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }
        pendingShare.update { (it + content).distinct() }
        if (uris.isNotEmpty() && content.isEmpty()) events.trySend(R.string.error)
    }

    fun selectShared() {
        if (!state.value.busy) select(pendingShare.getAndUpdate { emptyList() })
    }

    init { refresh {} }

    private fun refresh(change: () -> Unit) {
        state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val (files, folders) = withContext(Dispatchers.IO) {
                    change()
                    db.read(false) to db.read(true)
                }
                state.update { it.copy(files = files, folders = folders) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                events.trySend(R.string.error)
            } finally {
                state.update { it.copy(busy = false) }
            }
        }
    }

    fun select(uris: List<Uri>, folder: Boolean = false) {
        if (uris.isEmpty() || state.value.busy) return
        refresh {
            var temporary = false
            val items = uris.distinct().mapNotNull { uri ->
                runCatching { resolver.describe(uri, folder) }.getOrNull()?.also {
                    try {
                        resolver.takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: SecurityException) {
                        temporary = true
                    }
                }
            }
            if (items.size < uris.distinct().size) events.trySend(R.string.error)
            if (temporary) events.trySend(R.string.temporary)
            db.add(items, folder)
            if (!folder) state.update {
                it.copy(selection = (it.selection + items).distinctBy(Entry::uri))
            }
        }
    }

    fun forget(entry: Entry) {
        if (state.value.busy) return
        refresh {
            db.remove(entry.uri)
            exclude(entry)
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(entry.uri), FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    fun exclude(entry: Entry) = state.update { it.copy(selection = it.selection.filterNot { item -> item.uri == entry.uri }) }
    fun clearSelection() = state.update { it.copy(selection = emptyList()) }
}
