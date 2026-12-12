package com.diveloper.spotifixer

import android.app.Application
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

class MyApplication : Application() {
    val geckoRuntime: GeckoRuntime by lazy {
        GeckoRuntime.create(this)
    }
}