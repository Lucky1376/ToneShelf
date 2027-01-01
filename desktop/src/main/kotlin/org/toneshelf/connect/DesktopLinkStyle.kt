package org.toneshelf.connect

import androidx.compose.runtime.Composable
import pixelplayer.desktop.ui.LocalKeyboardFocus
import pixelplayer.desktop.ui.LocalPixelMotion
import pixelplayer.desktop.ui.SettingsThumb

@Composable internal fun linkKeyboardFocus() = LocalKeyboardFocus.current
@Composable internal fun linkMotion() = LocalPixelMotion.current
@Composable internal fun LinkSwitch(on: Boolean) = SettingsThumb(on)
