package app.vdvoem.widget.photos

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Один экземпляр Koin на процесс. Копии и индекс принадлежат текущему Android-профилю. */
class PhotoWidgets(context: Context, val onChanged: () -> Unit, val widgetIds: () -> List<Int>) {
    private val root = context.applicationContext.noBackupFilesDir
    private val images = PhotoImages(File(root, "widget-photos"), context.applicationContext.contentResolver)
    private val store = PreferenceDataStoreFactory.create { File(root, "widget-photos.preferences_pb") }
    private val key = stringPreferencesKey("library")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private suspend fun load(): PhotoLibrary = store.data.first()[key]?.let {
        json.decodeFromString<PhotoLibrary>(it)
    } ?: PhotoLibrary()

    private suspend fun save(library: PhotoLibrary) {
        store.edit { it[key] = json.encodeToString(library) }
    }

    private suspend fun <T> locked(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { action() }
    }

    /** publish должен передать ошибку launcher вызывающему коду. */
    suspend fun publishFrame(widgetId: Int, width: Int, height: Int, publish: (Bitmap?) -> Unit) {
        locked {
            if (widgetId <= 0 || widgetId !in widgetIds()) return@locked
            val library = load()
            val album = library.album(widgetId)
            val result = library.render(widgetId, System.currentTimeMillis()) { name ->
                images.frame(name, width, height, album.crop)
            }
            currentCoroutineContext().ensureActive()
            val confirmed = library.publishOrClear(widgetId, result, publish)
            if (confirmed !== library) withContext(NonCancellable) { save(confirmed) }
        }
    }

    suspend fun deleteWidget(widgetId: Int) {
        if (widgetId > 0) locked {
            val updated = load().deleted(widgetId)
            save(updated)
            images.clean(updated)
        }
    }

    internal val source = object : PhotoSource {
        override suspend fun select(id: Int, key: String?, publishedOnly: Boolean): Selection = locked {
            val library = load()
            val album = library.album(id)
            val ids = widgetIds().filter { it > 0 }.distinct().sorted()
            require(id == 0 || id in ids)
            val selected = library.selected(id, key, System.currentTimeMillis(), publishedOnly)
            Selection(id, ids, album, id in library.albums,
                selected, selected?.let { images.read(it)?.asImageBitmap() })
        }

        override suspend fun edit(id: Int, change: PhotoEdit) {
            locked {
                require(id == 0 || id in widgetIds())
                val library = load()
                val album = if (change == PhotoEdit.Reset) null else
                    library.album(id).edit(change, System.currentTimeMillis())
                val updated = library.replace(id, album)
                save(updated)
                images.clean(updated)
            }
            onChanged()
        }

        override suspend fun importPhotos(id: Int, sources: List<String>, replace: String?): Boolean {
            val count = locked {
                val library = load()
                val album = library.album(id)
                val cap = if (replace == null) PHOTO_LIMIT - album.photos.size else 1
                require(replace == null || replace in album.photos)
                try {
                    val added = sources.distinct().take(cap).mapNotNull {
                        currentCoroutineContext().ensureActive()
                        images.save(it)
                    }
                    if (added.isNotEmpty()) {
                        require(id == 0 || id in widgetIds())
                        val photos = if (replace == null) album.photos + added else
                            album.photos.map { if (it == replace) added.single() else it }
                        val updated = album.copy(photos = photos).restart(added.first(), System.currentTimeMillis())
                        save(library.replace(id, updated))
                    }
                    added.size
                } finally {
                    withContext(NonCancellable) { images.clean(load()) }
                }
            }
            if (count > 0) onChanged()
            return count == sources.size
        }
    }
}
