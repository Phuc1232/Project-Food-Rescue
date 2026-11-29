package com.foodrescue.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.request.Options
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.foodrescue.app.core.network.ApiImage
import com.foodrescue.app.di.NetworkModule

class FoodRescueApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        NetworkModule.init(this)
    }

    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(object : Mapper<ApiImage, String> {
                override fun map(data: ApiImage, options: Options): String =
                    checkNotNull(NetworkModule.http.retrofit.baseUrl().resolve(data.path)).toString()
            })
            add(OkHttpNetworkFetcherFactory(callFactory = { NetworkModule.http.client }))
        }
        // Protected endpoints use no-store; do not keep authenticated images across account changes.
        .memoryCache(null).diskCache(null)
        .build()
}
