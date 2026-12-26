// Copyright (c) 2026 Kinetix Droid — JustAGallery (MIT License)
package com.justagallery.app

import android.app.Application
import android.os.Build
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.ImageLoader
import coil.memory.MemoryCache
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.asCoroutineDispatcher
import coil.ImageLoaderFactory
import com.justagallery.app.data.*

class GalleryApp : Application(), ImageLoaderFactory {
    // Six workers, newest request first: tiles on screen now load before ones already scrolled past
    private val workers = ThreadPoolExecutor(6, 6, 0L, TimeUnit.MILLISECONDS, NewestFirstQueue()).asCoroutineDispatcher()

    lateinit var repository: MediaRepository
        private set

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        com.justagallery.app.ui.clearVaultShares(this)
        repository = MediaRepository(this)
    }

    override fun newImageLoader() = ImageLoader.Builder(this)
        .components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
            add(ThumbKeyer())
            add(ThumbFetcher.Factory())
        }
        .fetcherDispatcher(workers)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .build()
}

/** A queue that hands out the most recently added task first. */
private class NewestFirstQueue : LinkedBlockingDeque<Runnable>() {
    override fun offer(e: Runnable): Boolean = offerFirst(e)
}
