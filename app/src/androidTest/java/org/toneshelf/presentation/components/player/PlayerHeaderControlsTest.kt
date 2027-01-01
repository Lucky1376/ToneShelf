package org.toneshelf.presentation.components.player

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerHeaderControlsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun dragSavesOrderAndCollapsingKeepsTheFirstTwo() {
        var order = listOf("room", "studio", "output", "bookmark", "queue")
        val initial = order
        var taps = 0
        ui.setContent {
            var stored by remember { mutableStateOf(order) }
            var collapsed by remember { mutableStateOf(false) }
            PlayerHeaderControls(initial, stored, collapsed, 285.dp,
                onOrder = { stored = it; order = it }, onCollapse = { collapsed = !collapsed }) { action, _ ->
                FilledTonalButton(onClick = { taps++ }, modifier = Modifier.testTag(action),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(action.take(1))
                }
            }
        }
        val button = ui.onNodeWithTag("queue")
        button.performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(1, taps) }
        val distance = button.fetchSemanticsNode().boundsInRoot.width
        button.performTouchInput { down(center) }
        val hold = android.view.ViewConfiguration.getLongPressTimeout() + 200L
        ui.mainClock.advanceTimeBy(hold)
        android.os.SystemClock.sleep(hold)
        button.performTouchInput {
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-distance / 2f, 0f), delayMillis = 35L) }
            up()
        }
        ui.runOnIdle {
            assertEquals("queue", order.first())
            assertEquals(1, taps)
        }
        ui.onNodeWithContentDescription(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .targetContext.getString(org.toneshelf.R.string.shelf_fewer_controls)).performClick()
        ui.onNodeWithTag("queue").assertIsDisplayed()
        ui.onNodeWithTag("room").assertIsDisplayed()
        ui.onNodeWithTag("studio").assertDoesNotExist()
    }
}
