package dev.tuner.app

import android.app.Application
import dev.tuner.app.di.AppGraph

class TunerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
