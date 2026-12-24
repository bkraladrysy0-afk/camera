package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.screens.CameraNodeScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.PremiumScreen
import com.example.ui.theme.LocalMonitorTheme

object AppRoutes {
    const val HOME = "home"
    const val MONITOR = "monitor"
    const val CAMERA = "camera"
    const val PREMIUM = "premium"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
        )

        val app = application as LocalMonitorApp
        val licenseManager = app.container.licenseManager

        setContent {
            LocalMonitorTheme {
                val navController = rememberNavController()
                val licenseState by licenseManager.licenseState.collectAsState()

                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.HOME,
                ) {
                    composable(AppRoutes.HOME) {
                        HomeScreen(
                            licenseState = licenseState,
                            onOpenMonitor = { navController.navigate(AppRoutes.MONITOR) },
                            onOpenCamera = { navController.navigate(AppRoutes.CAMERA) },
                            onOpenPremium = { navController.navigate(AppRoutes.PREMIUM) },
                        )
                    }
                    composable(AppRoutes.MONITOR) {
                        MonitorScreen(
                            onBack = { navController.popBackStack() },
                            onOpenPremium = { navController.navigate(AppRoutes.PREMIUM) },
                        )
                    }
                    composable(AppRoutes.CAMERA) {
                        CameraNodeScreen(
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(AppRoutes.PREMIUM) {
                        PremiumScreen(
                            licenseState = licenseState,
                            licenseManager = licenseManager,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
