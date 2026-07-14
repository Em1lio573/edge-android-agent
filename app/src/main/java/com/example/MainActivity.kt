package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Constraints
import androidx.work.NetworkType
import com.example.presentation.MainAppNavigation
import com.example.service.SyncWorker
import com.example.ui.theme.MyApplicationTheme
import java.util.concurrent.TimeUnit

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    
    val app = application as MyApplication
    setupWorkManager(app.container.preferencesManager.syncIntervalSecs)
    setupNetworkMonitoring(app)

    setContent {
      MyApplicationTheme {
        MainAppNavigation(app)
      }
    }
  }

  private fun setupNetworkMonitoring(app: MyApplication) {
    val connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val networkRequest = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
        
    connectivityManager.registerNetworkCallback(networkRequest, object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            app.container.syncRepository.log("🌐 Conexión a internet restablecida.")
            
            // Forzar sync inmediato al volver la conexión
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val syncWorkRequest = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(this@MainActivity).enqueueUniqueWork(
                    "EdgeSyncWorker_Immediate",
                    androidx.work.ExistingWorkPolicy.REPLACE,
                    syncWorkRequest
                )
            } catch (e: Exception) {
                app.container.syncRepository.log("⚠️ Error encolando sync inmediato: ${e.message}")
            }
        }

        override fun onLost(network: Network) {
            app.container.syncRepository.log("⚠️ Sin conexión a internet. Esperando red...")
        }
    })
  }

  fun setupWorkManager(intervalSecs: Int) {
    try {
      WorkManager.getInstance(this).cancelAllWork()
      
      val constraints = Constraints.Builder()
          .setRequiredNetworkType(NetworkType.CONNECTED)
          .build()
          
      val syncWorkRequest = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
          .setConstraints(constraints)
          .setInitialDelay(intervalSecs.toLong(), TimeUnit.SECONDS)
          .build()
          
      WorkManager.getInstance(this).enqueueUniqueWork(
          "EdgeSyncWorker_Periodic",
          androidx.work.ExistingWorkPolicy.REPLACE,
          syncWorkRequest
      )
    } catch (e: Exception) {
      android.util.Log.e("MainActivity", "Failed to setup WorkManager: ${e.message}")
    }
  }
}

