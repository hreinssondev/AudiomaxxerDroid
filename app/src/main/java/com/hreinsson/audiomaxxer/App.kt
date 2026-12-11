package com.hreinsson.audiomaxxer

import android.app.Application
import com.hreinsson.audiomaxxer.ui.AppModel

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppModel.init(this)
    }
}
