package com.traveler

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.traveler.feature.home.HomeScreen
import com.traveler.feature.home.HomeViewModel
import com.traveler.feature.importtrip.ImportTripScreen
import com.traveler.feature.importtrip.ImportTripViewModel
import com.traveler.feature.trip.TravelDiaryScreen

class MainActivity : ComponentActivity() {

    private val updateViewModel by viewModels<com.traveler.feature.update.UpdateViewModel>()

    override fun onStart() {
        super.onStart()
        updateViewModel.check(automatic = true)
    }

    private val homeViewModel by viewModels<HomeViewModel>()
    private val importViewModel by viewModels<ImportTripViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent {
            MaterialTheme(colorScheme = com.traveler.feature.map.Atlas.palette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TravelerAppNavigation(
                        homeViewModel = homeViewModel,
                        importViewModel = importViewModel,
                        updateViewModel = updateViewModel
                    )
                    com.traveler.feature.update.UpdateNotifications(updateViewModel)
                }
            }
        }
    }
}

@Composable
fun TravelerAppNavigation(
    homeViewModel: HomeViewModel,
    importViewModel: ImportTripViewModel,
    updateViewModel: com.traveler.feature.update.UpdateViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                viewModel = homeViewModel,
                updateViewModel = updateViewModel,
                onLaunch = { id, action ->
                    navController.navigate("trip_detail/${android.net.Uri.encode(id)}?action=$action")
                },
                onOpenChapter = { tripId, day ->
                    navController.navigate("trip_detail/${android.net.Uri.encode(tripId)}?chapter=${android.net.Uri.encode(day)}")
                },
                onNavigateToNewTrip = { navController.navigate("import") },
                onNavigateToTripDetail = { tripId -> navController.navigate("trip_detail/${android.net.Uri.encode(tripId)}") }
            )
        }

        composable("import") {
            ImportTripScreen(
                viewModel = importViewModel,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToTripDetail = { tripId ->
                    navController.navigate("trip_detail/${android.net.Uri.encode(tripId)}") {
                        popUpTo("home")
                    }
                }
            )
        }

        composable(
            route = "trip_detail/{tripId}?chapter={chapter}&action={action}",
            arguments = listOf(navArgument("tripId") { type = NavType.StringType },
                navArgument("action") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("chapter") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { backStackEntry ->
            val tripId = backStackEntry.arguments?.getString("tripId") ?: ""
            // Each navigation entry owns its diary. A previous trip must never consume
            // the new entry's resume/day shortcut while fresh data is loading.
            TravelDiaryScreen(
                tripId = tripId,
                initialAction = backStackEntry.arguments?.getString("action"),
                initialChapter = backStackEntry.arguments?.getString("chapter"),
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
