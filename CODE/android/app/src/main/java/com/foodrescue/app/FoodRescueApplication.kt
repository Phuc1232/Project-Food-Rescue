package com.foodrescue.app

import android.app.Application
import com.foodrescue.app.di.NetworkModule

class FoodRescueApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NetworkModule.init(this)
    }
}
