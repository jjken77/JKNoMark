package com.jk.nomark

import android.app.Application
import com.jk.nomark.data.AppPrefs

class JkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(this)
    }
}
