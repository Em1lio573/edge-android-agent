package com.example.presentation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.MyApplication
import com.example.presentation.dashboard.DashboardScreen
import com.example.presentation.device.DeviceActiveScreen
import com.example.presentation.history.HistoryScreen
import com.example.presentation.settings.SettingsScreen
import com.example.presentation.login.LoginScreen
import com.example.presentation.chart.ChartScreen

@Composable
fun MainAppNavigation(app: MyApplication) {
    val navController = rememberNavController()

    val isLoggedIn = app.container.preferencesManager.jwtToken != null
    val startDestination = if (isLoggedIn) "dashboard" else "login"

    // Listen for session expiry globally
    LaunchedEffect(Unit) {
        app.container.apiClient.sessionExpiredFlow.collect {
            navController.navigate("login") {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val showBottomBar = currentRoute in listOf("dashboard", "device", "history", "settings", "demo")

    Scaffold(
        bottomBar = { if (showBottomBar) AppBottomBar(navController) }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("login") { 
                LoginScreen(app.container, onLoginSuccess = {
                    navController.navigate("dashboard") {
                        popUpTo("login") { inclusive = true }
                    }
                }) 
            }
            composable("dashboard") { DashboardScreen(app.container, navController) }
            composable("device") { DeviceActiveScreen(app, navController) }
            composable("history") { HistoryScreen(app.container) }
            composable("settings") { 
                SettingsScreen(app.container, onLogout = { 
                    navController.navigate("login") {
                        popUpTo(0) { inclusive = true }
                    }
                }) 
            }
            composable("demo") { com.example.presentation.demo.DemoScreen(app.container) }
            composable(
                route = "chart/{deviceIdentifier}",
            ) { backStackEntry ->
                val deviceIdentifier = backStackEntry.arguments?.getString("deviceIdentifier") ?: ""
                ChartScreen(appContainer = app.container, navController = navController, deviceIdentifier = deviceIdentifier)
            }
        }
    }
}

@Composable
fun AppBottomBar(navController: NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    NavigationBar {
        NavigationBarItem(
            icon = { Icon(Icons.Default.Info, contentDescription = "Dashboard") },
            label = { Text("Dashboard") },
            selected = currentRoute == "dashboard",
            onClick = {
                navController.navigate("dashboard") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
        NavigationBarItem(
            icon = { Icon(Icons.Default.Build, contentDescription = "Device") },
            label = { Text("Capture") },
            selected = currentRoute == "device",
            onClick = {
                navController.navigate("device") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
        NavigationBarItem(
            icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Logs") },
            label = { Text("Logs") },
            selected = currentRoute == "history",
            onClick = {
                navController.navigate("history") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
        NavigationBarItem(
            icon = { Icon(Icons.Default.PlayArrow, contentDescription = "Demo") },
            label = { Text("Demo") },
            selected = currentRoute == "demo",
            onClick = {
                navController.navigate("demo") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
        NavigationBarItem(
            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
            label = { Text("Settings") },
            selected = currentRoute == "settings",
            onClick = {
                navController.navigate("settings") {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        )
    }
}
