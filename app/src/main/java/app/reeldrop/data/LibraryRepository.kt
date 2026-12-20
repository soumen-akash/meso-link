package app.reeldrop.data

import android.content.Context
import app.reeldrop.domain.model.MediaLibraryItem
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class LibraryRepository(private val context: Context) {

    private val gson = Gson()
    private val storeFile = File(context.filesDir, "media_library_v2.json")
    private val lock = Any()

    private val _items = MutableStateFlow(loadFromDisk())
    val items: StateFlow<List<MediaLibraryItem>> = _items.asStateFlow()

    private fun loadFromDisk(): List<MediaLibraryItem> {
        synchronized(lock) {
            if (!storeFile.exists()) return emptyList()
            return runCatching {
                val json = storeFile.readText(Charsets.UTF_8)
                val type = object : TypeToken<List<MediaLibraryItem>>() {}.type
                val parsed: List<MediaLibraryItem> = gson.fromJson(json, type) ?: emptyList()
                parsed.sortedByDescending { it.createdAt }
            }.getOrDefault(emptyList())
        }
    }

    private fun persist(list: List<MediaLibraryItem>) {
        synchronized(lock) {
            val tmp = File(context.filesDir, "media_library_v2.json.tmp")
            tmp.writeText(gson.toJson(list), Charsets.UTF_8)
            tmp.renameTo(storeFile)
        }
    }

    fun addItem(item: MediaLibraryItem) {
        synchronized(lock) {
            val next = listOf(item) + _items.value.filterNot { it.id == item.id }
            _items.value = next
            persist(next)
        }
    }

    fun deleteItem(item: MediaLibraryItem, alsoDeleteFile: Boolean = true) {
        if (alsoDeleteFile) {
            StorageRouter.deleteSavedMedia(context, item.filePath, item.contentUri)
        }
        synchronized(lock) {
            val next = _items.value.filterNot { it.id == item.id }
            _items.value = next
            persist(next)
        }
    }

    fun removeMissingEntries() {
        synchronized(lock) {
            val next = _items.value.filter { item ->
                StorageRouter.resolvePlayableUri(context, item.filePath, item.contentUri) != null
            }
            if (next.size != _items.value.size) {
                _items.value = next
                persist(next)
            }
        }
    }
}
