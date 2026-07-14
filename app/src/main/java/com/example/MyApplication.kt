package com.example

import android.app.Application
import com.example.di.AppContainer

class MyApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        
        // Trigger sync if there are pending items from previous session
        try {
            com.example.service.SyncWorker.enqueue(this)
        } catch (e: Exception) {
            android.util.Log.e("MyApplication", "Failed to enqueue SyncWorker: ${e.message}")
        }
    }
}
