package com.aiyu.store

import android.app.Application
import android.content.Context
import com.aiyu.store.data.Notices
import com.aiyu.store.data.Store
import com.aiyu.store.data.UpdateWorker

class StoreApp : Application() {
    val store by lazy { Store(this) }

    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
        UpdateWorker.schedule(this)
    }
}

val Context.store: Store get() = (applicationContext as StoreApp).store
