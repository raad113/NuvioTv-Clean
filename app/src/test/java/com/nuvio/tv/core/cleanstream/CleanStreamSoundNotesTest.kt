package com.nuvio.tv.core.cleanstream

import com.nuvio.tv.core.cleanstream.SubtitleProfanity.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class CleanStreamSoundNotesTest {
    private fun cue(sec: Long, text: String) = Cue(sec * 1000, sec * 1000 + 2000, text)

    @Test fun groupsTellingNotesAndIgnoresOthers() {
        val cues = listOf(
            cue(100, "[kissing]"),
            cue(600, "(MOANING)"), cue(610, "[BreathingHeavily]"), cue(615, "I love you."),
            cue(1200, "[Scattered Moaning In Distance]"), // the injured, not a scene
            cue(1500, "[Kisses Her Hand]"), // harmless
            cue(1800, "[Breathing Hard]"), // running, on its own
        )
        val hints = CleanStreamSoundNotes.hints(cues)
        assertEquals(listOf("kissing", "sex"), hints.map { it.kind })
        assertEquals(97_000L, hints[0].startMs)
        assertEquals(597_000L, hints[1].startMs)
    }
}
