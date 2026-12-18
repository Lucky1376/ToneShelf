package org.toneshelf.presentation.components.scoped

import androidx.compose.runtime.Composable
import org.toneshelf.data.yandexmusic.isYandexTrack
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import org.toneshelf.presentation.navigation.Screen
import org.toneshelf.presentation.navigation.navigateSafelyReplacing
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun PlayerAlbumNavigationEffect(
    navController: NavHostController,
    sheetCollapsedTargetY: Float,
    sheetMotionController: SheetMotionController,
    playerViewModel: PlayerViewModel
) {
    val latestSheetCollapsedTargetY by rememberUpdatedState(sheetCollapsedTargetY)
    LaunchedEffect(navController) {
        playerViewModel.albumNavigationRequests.collectLatest { albumId ->
            sheetMotionController.snapCollapsed(latestSheetCollapsedTargetY)
            playerViewModel.collapsePlayerSheet()

            val song = playerViewModel.stablePlayerState.value.currentSong
            val isYandex = song != null && isYandexTrack(song.path) && song.albumId == albumId
            navController.navigateSafelyReplacing(
                route = if (isYandex) Screen.YandexMusic.createRoute(albumId = albumId)
                    else Screen.AlbumDetail.createRoute(albumId),
                patternToPop = if (isYandex) Screen.YandexMusic.route else Screen.AlbumDetail.route
            )
        }
    }
}
