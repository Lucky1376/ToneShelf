package org.toneshelf.presentation.components.scoped

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import org.toneshelf.presentation.navigation.Screen
import org.toneshelf.presentation.navigation.openYandexDetail
import org.toneshelf.presentation.navigation.navigateSafely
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
        playerViewModel.albumNavigationRequests.collectLatest { (albumId, isYandex, vkPath) ->
            sheetMotionController.snapCollapsed(latestSheetCollapsedTargetY)
            playerViewModel.collapsePlayerSheet()

            if (vkPath != null) {
                navController.navigateSafely(Screen.VkMusic.createRoute(vkPath)) { launchSingleTop = false }
            } else if (isYandex) {
                navController.openYandexDetail(albumId = albumId)
            } else {
                navController.navigateSafelyReplacing(
                    route = Screen.AlbumDetail.createRoute(albumId),
                    patternToPop = Screen.AlbumDetail.route,
                )
            }
        }
    }
}
