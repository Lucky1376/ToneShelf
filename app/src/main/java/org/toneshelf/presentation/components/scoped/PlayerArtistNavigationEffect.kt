package org.toneshelf.presentation.components.scoped

import org.toneshelf.presentation.navigation.navigateSafelyReplacing

import androidx.compose.runtime.Composable
import org.toneshelf.data.yandexmusic.isYandexTrack
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import org.toneshelf.presentation.navigation.Screen
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun PlayerArtistNavigationEffect(
    navController: NavHostController,
    sheetCollapsedTargetY: Float,
    sheetMotionController: SheetMotionController,
    playerViewModel: PlayerViewModel
) {
    val latestSheetCollapsedTargetY by rememberUpdatedState(sheetCollapsedTargetY)
    LaunchedEffect(navController) {
        playerViewModel.artistNavigationRequests.collectLatest { artistId ->
            sheetMotionController.snapCollapsed(latestSheetCollapsedTargetY)
            playerViewModel.collapsePlayerSheet()

            val song = playerViewModel.stablePlayerState.value.currentSong
            val isYandex = song != null && isYandexTrack(song.path) && song.artists.any { it.id == artistId }
            navController.navigateSafelyReplacing(
                route = if (isYandex) Screen.YandexMusic.createRoute(artistId = artistId)
                    else Screen.ArtistDetail.createRoute(artistId),
                patternToPop = if (isYandex) Screen.YandexMusic.route else Screen.ArtistDetail.route
            )
        }
    }
}
