package com.zuraruldev.mikusongstracker.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MikuThemeTokensTest {
    @Test
    fun paletteMatchesMikuRayDarkTealSpec() {
        assertEquals(0xFF0E1513L, MikuColors.Background.value.shr(32).toLong())
        assertEquals(0xFF161D1CL, MikuColors.Card.value.shr(32).toLong())
        assertEquals(0xFF1A2120L, MikuColors.CardElevated.value.shr(32).toLong())
        assertEquals(0xFF252B2AL, MikuColors.ChipSurface.value.shr(32).toLong())
        assertEquals(0xFF334B47L, MikuColors.SecondaryContainer.value.shr(32).toLong())
        assertEquals(0xFF82D5C8L, MikuColors.Primary.value.shr(32).toLong())
        assertEquals(0xFF39C5BBL, MikuColors.BrandTeal.value.shr(32).toLong())
        assertEquals(0xFF003731L, MikuColors.OnPrimary.value.shr(32).toLong())
        assertEquals(0xFF005048L, MikuColors.PrimaryContainer.value.shr(32).toLong())
        assertEquals(0xFF9EF2E4L, MikuColors.OnPrimaryContainer.value.shr(32).toLong())
        assertEquals(0xFFDDE4E1L, MikuColors.OnSurface.value.shr(32).toLong())
        assertEquals(0xFFBEC9C6L, MikuColors.OnSurfaceVariant.value.shr(32).toLong())
        assertEquals(0xFF899390L, MikuColors.Outline.value.shr(32).toLong())
        assertEquals(0xFFE58C8AL, MikuColors.AccentCoral.value.shr(32).toLong())
        assertEquals(0xFF7FD192L, MikuColors.AccentMint.value.shr(32).toLong())
        assertEquals(0xFFFFB74DL, MikuColors.Warning.value.shr(32).toLong())
        assertEquals(0xFFFFB4ABL, MikuColors.Error.value.shr(32).toLong())
    }

    @Test
    fun timeGreetingCoversAllDayPeriods() {
        for (hour in 0..23) {
            assertTrue("Hour $hour greeting should not be blank", timeGreetingForHour(hour).isNotBlank())
        }
        assertTrue(timeGreetingForHour(8).isNotBlank())
        assertTrue(timeGreetingForHour(14).isNotBlank())
        assertNotEquals(timeGreetingForHour(23), timeGreetingForHour(10))
        assertNotEquals(timeGreetingForHour(10), timeGreetingForHour(14))
        assertNotEquals(timeGreetingForHour(14), timeGreetingForHour(19))
        assertNotEquals(timeGreetingForHour(19), timeGreetingForHour(2))
    }
}
