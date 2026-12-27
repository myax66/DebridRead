package io.github.debridread

import android.app.Application
import io.github.debridread.data.ConnectionStore
import io.github.debridread.data.DebridReadDatabase
import io.github.debridread.data.LibraryRepository
import io.github.debridread.data.PreferencesRepository
import io.github.debridread.data.RoomMagnetRegistry
import io.github.debridread.network.CatalogClient
import io.github.debridread.network.DownloadManager
import io.github.debridread.network.RecommendationEngine
import io.github.debridread.network.StandaloneConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class DebridReadApplication : Application() {
    lateinit var database: DebridReadDatabase
        private set
    lateinit var connectionStore: ConnectionStore
        private set
    lateinit var preferences: PreferencesRepository
        private set
    lateinit var library: LibraryRepository
        private set
    lateinit var magnetRegistry: RoomMagnetRegistry
        private set
    lateinit var downloads: DownloadManager
        private set
    lateinit var catalog: CatalogClient
        private set
    lateinit var recommendations: RecommendationEngine
        private set

    private val _config = MutableStateFlow(StandaloneConfig())
    val config: StateFlow<StandaloneConfig> = _config.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        database = DebridReadDatabase.getInstance(this)
        connectionStore = ConnectionStore(this)
        preferences = PreferencesRepository(this)
        library = LibraryRepository(this, database)
        magnetRegistry = RoomMagnetRegistry(database.magnetRegistry())
        downloads = DownloadManager(this)
        catalog = CatalogClient()
        recommendations = RecommendationEngine(catalog)
        _config.value = connectionStore.read()
    }

    fun updateConfig(newConfig: StandaloneConfig) {
        connectionStore.save(newConfig)
        _config.value = newConfig
    }
}
