// SPDX-License-Identifier: GPL-3.0-or-later
package pixelplayer.desktop.audio

import pixelplayer.desktop.i18n.tr

/** Built-in presets from the Android player for the same ten bands, in dB. */
internal enum class EqualizerPreset(private val sourceLabel: String, val bandLevels: List<Int>) {
    FLAT("Ровный", listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
    ROCK("Рок", listOf(5, 4, 3, 1, -1, -1, 1, 3, 4, 5)),
    POP("Поп", listOf(-1, 2, 4, 5, 5, 4, 2, 1, 2, 2)),
    HIP_HOP("Хип-хоп", listOf(6, 8, 4, 1, -1, -1, 1, 1, 3, 4)),
    JAZZ("Джаз", listOf(3, 2, 1, 2, -1, -1, 0, 2, 3, 4)),
    CLASSICAL("Классика", listOf(4, 3, 2, 1, -1, -1, 0, 2, 4, 4)),
    ELECTRONIC("Электроника", listOf(5, 6, 2, 0, -1, 1, 0, 2, 6, 7)),
    BASS_BOOST("Бас", listOf(7, 9, 6, 3, 0, 0, 0, 0, 0, 0)),
    TREBLE_BOOST("Высокие", listOf(0, 0, 0, 0, 0, 1, 3, 6, 8, 9)),
    VOCAL("Вокал", listOf(-3, -2, -1, 2, 5, 6, 5, 3, 1, 0));

    val label: String get() = tr(sourceLabel)
}
