package pixelplayer.desktop.platform

internal const val TITLE_BAR_HEIGHT = 36
internal const val TITLE_BUTTON_WIDTH = 46

internal enum class WindowArea(val native: Int) {
    Client(1), Caption(2), Maximize(9),
    Left(10), Right(11), Top(12), TopLeft(13), TopRight(14),
    Bottom(15), BottomLeft(16), BottomRight(17),
}

internal fun windowArea(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    edge: Int,
    captionHeight: Int,
    buttonWidth: Int,
    canResize: Boolean,
    fullscreen: Boolean,
): WindowArea {
    if (fullscreen || x !in 0 until width || y !in 0 until height) return WindowArea.Client
    if (canResize && edge > 0) {
        val left = x < edge
        val right = x >= width - edge
        if (y < edge) return when {
            left -> WindowArea.TopLeft
            right -> WindowArea.TopRight
            else -> WindowArea.Top
        }
        if (y >= height - edge) return when {
            left -> WindowArea.BottomLeft
            right -> WindowArea.BottomRight
            else -> WindowArea.Bottom
        }
        if (left) return WindowArea.Left
        if (right) return WindowArea.Right
    }
    if (y >= captionHeight) return WindowArea.Client
    return when {
        x < width - buttonWidth * 3 -> WindowArea.Caption
        x in width - buttonWidth * 2 until width - buttonWidth -> WindowArea.Maximize
        else -> WindowArea.Client
    }
}
