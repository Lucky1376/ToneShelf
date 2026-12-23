package org.toneshelf.presentation.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.toneshelf.data.vkmusic.VkSignInRequired

class VkSignInTest {
    @Test
    fun singleConfirmationHandlesDelayedAccess() = runTest {
        var calls = 0
        assertTrue(confirmVkSignIn {
            if (++calls == 1) throw VkSignInRequired()
        })
        assertEquals(2, calls)
    }

    @Test
    fun unconfirmedAccessKeepsTheDialogOpen() = runTest {
        var calls = 0
        assertFalse(confirmVkSignIn {
            calls++
            throw VkSignInRequired()
        })
        assertEquals(2, calls)
    }

    @Test
    fun dismissingTheDialogCancelsConfirmation() {
        assertThrows<CancellationException> {
            runTest { confirmVkSignIn { throw CancellationException() } }
        }
    }
}
