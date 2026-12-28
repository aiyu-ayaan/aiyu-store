package com.aiyu.store

import android.app.Application
import android.content.Context
import com.aiyu.store.data.Notices
import com.aiyu.store.data.Store
import com.aiyu.store.data.UpdateWorker
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.IOException
import okhttp3.OkHttpClient

class StoreApp : Application(), SingletonImageLoader.Factory {
    val store by lazy { Store(this) }

    override fun onCreate() {
        super.onCreate()
        Notices.createChannels(this)
        UpdateWorker.schedule(this)
    }

    /** Coil keeps every answer, so a picture that was missing once would stay missing. A failure is thrown before that. */
    override fun newImageLoader(context: Context): ImageLoader {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            chain.proceed(chain.request()).also { answer ->
                if (answer.code >= 400) {
                    answer.close()
                    throw IOException("HTTP ${answer.code}")
                }
            }
        }.build()
        return ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory({ client })) }.build()
    }
}

val Context.store: Store get() = (applicationContext as StoreApp).store
