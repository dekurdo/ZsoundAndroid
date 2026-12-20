package app.zsound.android

import android.app.Application
import app.zsound.android.data.LibraryRepository
import app.zsound.android.data.OfflineRepository
import app.zsound.android.data.ReleaseRadarRepository
import app.zsound.android.data.YouTubeClient
import app.zsound.android.player.PlayerController
import app.zsound.android.ui.theme.DominantColorCache
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

class ZsoundApplication : Application(), ImageLoaderFactory {
    lateinit var libraryRepository: LibraryRepository
        private set
    lateinit var offlineRepository: OfflineRepository
        private set
    lateinit var releaseRadarRepository: ReleaseRadarRepository
        private set
    lateinit var playerController: PlayerController
        private set
    lateinit var accountManager: app.zsound.android.data.AccountManager
        private set

    override fun onCreate() {
        super.onCreate()
        YouTubeClient.initCache(cacheDir)
        app.zsound.android.data.ZsoundAudioExtractor.initDiskCache(cacheDir)
        libraryRepository = LibraryRepository(this)
        val savedCapMb = getSharedPreferences(
            app.zsound.android.data.AudioDiskCache.PREFS_NAME,
            MODE_PRIVATE
        ).getInt(
            app.zsound.android.data.AudioDiskCache.KEY_MAX_MB,
            app.zsound.android.data.AudioDiskCache.DEFAULT_MAX_MB
        )
        app.zsound.android.data.AudioDiskCache.init(this, savedCapMb)
        offlineRepository = OfflineRepository(this)
        releaseRadarRepository = ReleaseRadarRepository(this)
        playerController = PlayerController(this, libraryRepository, offlineRepository)
        accountManager = app.zsound.android.data.AccountManager(this, libraryRepository)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            Coil.imageLoader(this).memoryCache?.clear()
            YouTubeClient.clearMemoryCaches()
            DominantColorCache.clear()
            playerController.trimMemory()
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("zs_img_cache"))
                    .maxSizeBytes(180L * 1024L * 1024L)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
