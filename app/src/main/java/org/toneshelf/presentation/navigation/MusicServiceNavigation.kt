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
        if (currentDestination?.route == Screen.YandexMusic.route) popBackStack()
        true
    }
    Screen.YandexMusic -> {
        navigateSafely(Screen.YandexMusic.createRoute()) { launchSingleTop = true }
        true
    }
    else -> false
}
