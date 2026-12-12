package app.vdvoem.core.data.platform

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import okio.Path.Companion.toPath

private val preferencesLock = PlatformLock()
private val preferencesStores = mutableMapOf<String, DataStore<Preferences>>()

/**
 * Единственный DataStore на абсолютный путь в процессе, в том числе для разных DI-контейнеров.
 * Android-путь совпадает с прежним preferencesDataStore(name):
 * files/datastore/<name>.preferences_pb. Имена файлов и ключи не мигрируют и не сбрасываются.
 */
fun preferencesDataStore(context: PlatformContext, name: String): DataStore<Preferences> {
    require(name.isNotBlank() && '/' !in name && '\\' !in name) {
        "Имя DataStore должно быть непустым именем файла"
    }
    val path = "${appFilesDirectory(context)}/datastore/$name.preferences_pb".toPath()
    return preferencesLock.withLock {
        preferencesStores.getOrPut(path.toString()) {
            PreferenceDataStoreFactory.createWithPath(produceFile = { path })
        }
    }
}
