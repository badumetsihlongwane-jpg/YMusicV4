package io.ymusic.sonora.music

import androidx.compose.ui.graphics.Color
import io.ymusic.ui.AppBrand
import io.ymusic.ui.contrastRatio
import io.ymusic.ui.designPaletteFor
import io.ymusic.ui.isDarkTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SonoraThemeTest {

    @Test
    fun sonora_defaults_to_dark_first_even_when_system_is_light() {
        assertTrue(isDarkTheme(theme = "", systemDark = false, brand = AppBrand.Sonora))
        val palette = designPaletteFor(theme = "", systemDark = false, brand = AppBrand.Sonora)
        assertTrue(palette.isDark)
        assertTrue(palette.isSonora)
        assertTrue(contrastRatio(palette.Accent, palette.OnAccent) >= 4.5f)
    }

    @Test
    fun sonora_respects_explicit_light_and_amoled_choices() {
        val light = designPaletteFor(theme = "light", systemDark = true, brand = AppBrand.Sonora)
        assertFalse(light.isDark)
        assertTrue(light.isSonora)

        val amoled = designPaletteFor(theme = "amoled", systemDark = false, brand = AppBrand.Sonora)
        assertTrue(amoled.isDark)
        assertEquals(Color.Black, amoled.Surface)
    }

    @Test
    fun ymusic_keeps_system_following_default_unchanged() {
        assertFalse(isDarkTheme(theme = "", systemDark = false, brand = AppBrand.YMusic))
        assertTrue(isDarkTheme(theme = "", systemDark = true, brand = AppBrand.YMusic))
    }
}
