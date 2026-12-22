package com.hreinsson.audiomaxxer

import android.app.Application
import com.hreinsson.audiomaxxer.audio.ConnectionLog
import com.hreinsson.audiomaxxer.ui.AppModel

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ConnectionLog.appStarted(this)
        AppModel.init(this)
    }
}
