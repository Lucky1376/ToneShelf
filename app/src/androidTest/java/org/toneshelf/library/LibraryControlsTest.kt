package org.toneshelf.library

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.toneshelf.hasPlayerOverlay
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryControlsTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun editorAppliesVisibilityAndOrderTogether() {
        var result: LayoutOrder? = null
        ui.setContent {
            OrderEditor("Меню трека", linkedMapOf("send" to "Отправить на устройство",
                "last" to "В конец очереди", "info" to "О файле"), LayoutOrder(), true, {}) { result = it }
        }
        ui.onNodeWithContentDescription("Ниже · Отправить на устройство").performClick()
        ui.onNodeWithText("О файле").assertIsOn().performClick()
        ui.onNodeWithText("О файле").assertIsOff()
        ui.onNodeWithText("О файле", useUnmergedTree = true).performClick()
        ui.onNodeWithText("О файле").assertIsOn()
        ui.onNodeWithText("О файле").performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("О файле").assertIsOff()
        ui.runOnIdle { assertThat(result).isNull() }
        ui.onNodeWithText("Готово").performClick()
        ui.runOnIdle { assertThat(result).isEqualTo(LayoutOrder(listOf("last", "send", "info"), setOf("info"))) }
    }

    @Test
    fun lineStylesAreIndependentAndCancelDiscardsChanges() {
        var result = ReadingStyle()
        ui.setContent { LineOptions(result, true, 24f) { result = it } }
        ui.onNodeWithText("Оформление строк").performClick()
        ui.onNodeWithText("Узкий").performScrollTo().performClick()
        ui.onNodeWithText("Отмена").performClick()
        ui.runOnIdle { assertThat(result).isEqualTo(ReadingStyle()) }
        ui.onNodeWithText("Оформление строк").performClick()
        ui.onNodeWithText("Широкий").performScrollTo().performClick()
        ui.onNodeWithText("Остальные").performScrollTo().performClick()
        ui.onNodeWithText("С засечками").performScrollTo().performClick()
        ui.onNodeWithText("Сохранить").performClick()
        ui.runOnIdle {
            assertThat(result.active.face).isEqualTo("wide")
            assertThat(result.other.face).isEqualTo("serif")
        }
    }

    @Test
    fun eachBandCanBeAdjustedWithoutDragging() {
        var changed: Pair<Int, Int>? = null
        ui.setContent { SoundCurve(List(10) { 0 }, true) { band, gain -> changed = band to gain } }
        ui.onNodeWithContentDescription("250 Hz").performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        ui.runOnIdle { assertThat(changed).isEqualTo(3 to 6) }
    }

    @Test
    fun releasingCompareRestoresProcessedSound() {
        var bypass = false
        ui.setContent { SoundCompare("Сравнить", "Без эффектов", "Отменить", true, { bypass = it }, {}) }
        ui.onNodeWithText("Сравнить").performTouchInput { down(center) }
        ui.onNodeWithText("Без эффектов").assertIsDisplayed()
        ui.runOnIdle { assertThat(bypass).isTrue() }
        ui.onNodeWithText("Без эффектов").performTouchInput { up() }
        ui.runOnIdle { assertThat(bypass).isFalse() }
    }

    @Test
    fun dismissingASeparateDialogRestoresTheBackground() {
        val open = androidx.compose.runtime.mutableStateOf(false)
        lateinit var host: android.view.View
        ui.setContent {
            host = androidx.compose.ui.platform.LocalView.current.rootView
            if (open.value) {
                OrderEditor("Разделы", mapOf("now" to "Сейчас"), LayoutOrder(), true, { open.value = false }) {}
            }
        }
        ui.runOnIdle { open.value = true }
        ui.onNodeWithText("Разделы").assertIsDisplayed()
        ui.runOnIdle { assertThat(host.hasPlayerOverlay()).isTrue() }
        ui.onNodeWithText("Отмена").performClick()
        ui.onNodeWithText("Разделы").assertDoesNotExist()
        ui.runOnIdle { assertThat(host.hasPlayerOverlay()).isFalse() }
    }
}
