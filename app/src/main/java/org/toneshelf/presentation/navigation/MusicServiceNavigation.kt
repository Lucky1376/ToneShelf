package org.toneshelf.presentation.navigation

import androidx.navigation.NavHostController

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
