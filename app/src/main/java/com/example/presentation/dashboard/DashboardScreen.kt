package com.example.presentation.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.data.local.ReadingEntity
import com.example.di.AppContainer
import kotlinx.coroutines.launch
import java.time.Instant

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    appContainer: AppContainer, 
    navController: NavHostController,
    viewModel: DashboardViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = DashboardViewModelFactory(appContainer)
    )
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Dashboard") },
                actions = {
                    IconButton(onClick = { viewModel.loadData() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync now")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).padding(16.dp).fillMaxSize()) {
            uiState.user?.let { user ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("Bienvenido, ${user.fullName ?: user.email}", style = MaterialTheme.typography.titleMedium)
                                Text(user.email ?: "", style = MaterialTheme.typography.bodyMedium)
                            }
                            TextButton(onClick = { viewModel.logout() }) {
                                Text("Salir →")
                            }
                        }
                    }
                }
            }

            Text("Mis Dispositivos (${uiState.devices.size} en total)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))

            if (uiState.loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (uiState.devices.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No devices synced yet.")
                }
            } else {
                LazyColumn {
                    items(uiState.devices) { dw ->
                        val dev = dw.device
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(modifier = Modifier.size(12.dp).background(
                                        color = if (dev.isOnline == true) Color.Green else Color.Red,
                                        shape = androidx.compose.foundation.shape.CircleShape
                                    ))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(dev.name ?: "Unknown", style = MaterialTheme.typography.titleMedium)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                val subText = listOfNotNull(dev.sublocation, dev.machineType).joinToString(" · ")
                                if (subText.isNotEmpty()) {
                                    Text(subText, style = MaterialTheme.typography.bodyMedium)
                                }
                                Text(dev.deviceIdentifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                
                                Spacer(modifier = Modifier.height(8.dp))
                                
                                if (dw.latest.isEmpty()) {
                                    Text("Sin datos recientes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    dw.latest.forEach { (vr, r) ->
                                        Text("$vr: ${r.value}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    
                                    val mostRecent = dw.latest.values.maxOfOrNull {
                                        try {
                                            java.time.Instant.parse(it.ts).toEpochMilli()
                                        } catch(e:Exception){ 0L }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    if (mostRecent != null && mostRecent > 0) {
                                        val secs = (System.currentTimeMillis() - mostRecent) / 1000
                                        Text("Última vez: hace ${secs}s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = { navController.navigate("chart/${dev.deviceIdentifier}") },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Ver Gráfica")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

