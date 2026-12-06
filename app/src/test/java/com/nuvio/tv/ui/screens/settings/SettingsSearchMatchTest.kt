package com.nuvio.tv.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchMatchTest {

    @Test
    fun `the start of the title scores highest`() {
        assertEquals(3, settingsSearchScore("Subtitle size", "sub"))
        assertEquals(3, settingsSearchScore("Subtitle size", "SUBT"))
    }

    @Test
    fun `the start of any word matches`() {
        assertEquals(2, settingsSearchScore("Default subtitle language", "sub"))
        assertEquals(2, settingsSearchScore("Mute bad language using subtitles", "mute lang"))
    }

    @Test
    fun `inside a word matches weakest, and every typed word must match`() {
        assertEquals(1, settingsSearchScore("Autoplay", "play"))
        assertEquals(0, settingsSearchScore("Subtitle size", "sub colour"))
        assertEquals(0, settingsSearchScore("Subtitle size", "   "))
    }

    @Test
    fun `accents and Arabic letter forms are ignored`() {
        assertEquals(3, settingsSearchScore("Subtítulos", "subtitulos"))
        assertEquals(3, settingsSearchScore("إرسال تقارير الأعطال", "ارسال"))
        assertTrue(settingsSearchScore("صوت الترحيب", "الترحيب") > 0)
    }

    @Test
    fun `Arabic words match without al`() {
        assertEquals(2, settingsSearchScore("كتم الألفاظ السيئة باستخدام الترجمة", "ترجمة"))
    }
}
