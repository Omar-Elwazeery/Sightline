package com.sightline.app

import android.app.Application
import com.sightline.app.crash.CrashReporter

class SightlineApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
