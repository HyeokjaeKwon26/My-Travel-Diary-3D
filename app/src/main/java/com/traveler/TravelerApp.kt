package com.traveler

import android.app.Application

class TravelerApp : Application(), coil.ImageLoaderFactory {
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(coil.decode.VideoFrameDecoder.Factory()) }.build()

    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
            com.traveler.feature.home.LibraryIndex.trimMemory()
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            com.traveler.core.media.LandmarkEngines.discard()
            com.traveler.core.media.WorldPlaces.trim()
            com.traveler.feature.map.renderer.EarthSurface.trim()
        }
    }

    override fun onCreate() {
        super.onCreate()
        com.traveler.feature.home.LibraryIndex.attach(this)
        com.traveler.core.media.WorldPlaces.architecture = com.traveler.core.media.PlaceIndex { assets.open("architecture.gaz") }
        com.traveler.core.media.WorldPlaces.index = com.traveler.core.media.PlaceIndex { assets.open("world.gaz") }
        // P1-03: Do not initialize TimeShape on app start.
        // Saved trips already have persisted timezones, so TimeShape is lazily initialized
        // only when CreateTripUseCase actually requires geographic polygon resolution.
    }
}
