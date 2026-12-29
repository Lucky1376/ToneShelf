package org.toneshelf.presentation.navigation

import androidx.navigation.NavHostController

internal fun NavHostController.openYandexDetail(artistId: Long = 0L, albumId: Long = 0L) {
    val entry = currentBackStackEntry
    if (entry?.destination?.route == Screen.YandexMusic.route &&
        entry.arguments?.getLong("artistId") == artistId && entry.arguments?.getLong("albumId") == albumId
    ) return
    navigateSafely(Screen.YandexMusic.createRoute(artistId, albumId)) { launchSingleTop = false }
}

internal fun NavHostController.handleMusicServiceTab(screen: Screen): Boolean = when (screen) {
    Screen.MusicServicesBack -> {
        while (currentDestination?.route in setOf(Screen.YandexMusic.route, Screen.VkMusic.route)) {
            if (!popBackStack()) break
        }
        true
    }
    Screen.YandexMusic, Screen.VkMusic -> {
        val route = if (screen == Screen.VkMusic) Screen.VkMusic.createRoute() else Screen.YandexMusic.createRoute()
        navigateSafely(route) {
            if (currentDestination?.route in setOf(Screen.YandexMusic.route, Screen.VkMusic.route)) {
                popUpTo(currentDestination!!.id) { inclusive = true }
            }
            launchSingleTop = true
        }
        true
    }
    else -> false
}
