package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The player's skip decisions (CleanStreamRules) and the skips saved on the TV. */
class CleanStreamRulesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scene = CleanSkip(startMs = 10_000, endMs = 20_000, channel = "both", label = "Nudity")
    private val unconfirmedScene = CleanSkip(startMs = 30_000, endMs = 40_000, channel = "both", label = "Kissing")
    private val unconfirmedWord = CleanSkip(startMs = 50_000, endMs = 51_000, channel = "audio", label = "Language")

    // --- Server answers ---------------------------------------------------

    @Test
    fun onlyRealAnswersCountAsLoaded() {
        assertTrue(CleanStreamRules.serverAnswered(200))
        assertTrue(CleanStreamRules.serverAnswered(404)) // the server knows nothing about the title
        assertFalse(CleanStreamRules.serverAnswered(-1)) // no connection
        assertFalse(CleanStreamRules.serverAnswered(500))
        assertFalse(CleanStreamRules.serverAnswered(502))
        assertFalse(CleanStreamRules.serverAnswered(429))
        assertFalse(CleanStreamRules.serverAnswered(401)) // e.g. a rejected editor key
    }

    @Test
    fun retriesAreSpacedOutAndStop() {
        val waits = CleanStreamRules.RETRY_DELAYS_MS
        assertTrue(waits.isNotEmpty())
        assertEquals(waits.sorted(), waits)
        assertTrue(waits.sum() <= 15 * 60_000L)
    }

    // --- Children's and adult profiles -----------------------------------

    @Test
    fun childrensProfilesSkipUnconfirmedScenesToo() {
        val list = CleanStreamRules.candidates(true, listOf(scene), listOf(unconfirmedScene, unconfirmedWord))
        assertEquals(listOf(scene, unconfirmedScene, unconfirmedWord), list)
    }

    @Test
    fun adultProfilesOnlyMuteUnconfirmedWordsByThemselves() {
        val list = CleanStreamRules.candidates(false, listOf(scene), listOf(unconfirmedScene, unconfirmedWord))
        assertEquals(listOf(scene, unconfirmedWord), list)
    }

    @Test
    fun childrensProfilesPauseOnlyWhenNothingCouldBeLoaded() {
        assertTrue(CleanStreamRules.pauseForMissingSkips(SkipsSource.FAILED, skipsByThemselves = true))
        assertFalse(CleanStreamRules.pauseForMissingSkips(SkipsSource.SAVED, skipsByThemselves = true))
        assertFalse(CleanStreamRules.pauseForMissingSkips(SkipsSource.SERVER, skipsByThemselves = true))
        assertFalse(CleanStreamRules.pauseForMissingSkips(SkipsSource.FAILED, skipsByThemselves = false))
    }

    // --- Which scene is playing, and where a skip lands -------------------

    @Test
    fun safetyMarginStartsTheSceneEarly() {
        val list = listOf(scene)
        assertNull(CleanStreamRules.activeScene(8_999, list, offsetMs = 0, marginMs = 1_000, endMarginMs = 300))
        assertEquals(scene, CleanStreamRules.activeScene(9_000, list, offsetMs = 0, marginMs = 1_000, endMarginMs = 300))
        // Ends 300 ms before the padded end (21 000 - 300)
        assertEquals(scene, CleanStreamRules.activeScene(20_699, list, offsetMs = 0, marginMs = 1_000, endMarginMs = 300))
        assertNull(CleanStreamRules.activeScene(20_700, list, offsetMs = 0, marginMs = 1_000, endMarginMs = 300))
    }

    @Test
    fun timingAdjustmentMovesTheScene() {
        val list = listOf(scene)
        assertNull(CleanStreamRules.activeScene(10_500, list, offsetMs = 2_000, marginMs = 0, endMarginMs = 0))
        assertEquals(scene, CleanStreamRules.activeScene(12_000, list, offsetMs = 2_000, marginMs = 0, endMarginMs = 0))
    }

    @Test
    fun aDisabledSceneIsNotSkipped() {
        assertNull(CleanStreamRules.activeScene(15_000, listOf(scene), 0, 1_000, 300, isDisabled = { it == scene }))
    }

    @Test
    fun skipLandsJustAfterThePaddedEnd() {
        assertEquals(21_050L, CleanStreamRules.skipTarget(scene, offsetMs = 0, marginMs = 1_000, durationMs = 0))
        assertEquals(23_050L, CleanStreamRules.skipTarget(scene, offsetMs = 2_000, marginMs = 1_000, durationMs = 0))
        // Never past the end of the video
        assertEquals(20_500L, CleanStreamRules.skipTarget(scene, offsetMs = 0, marginMs = 1_000, durationMs = 20_500))
    }

    // --- Marking a missed scene ------------------------------------------

    @Test
    fun markedScenesAreSentWithoutThisTvsAdjustment() {
        assertEquals(8_000L to 18_000L, CleanStreamRules.markedSpan(10_000, 20_000, offsetMs = 2_000))
        assertEquals(0L to 3_000L, CleanStreamRules.markedSpan(1_000, 5_000, offsetMs = 2_000))
    }

    @Test
    fun aMarkUnderOneSecondIsNotSent() {
        assertNull(CleanStreamRules.markedSpan(10_000, 10_999, offsetMs = 0))
        assertNotNull(CleanStreamRules.markedSpan(10_000, 11_000, offsetMs = 0))
    }

    // --- Skips saved on the TV -------------------------------------------

    @Test
    fun savedSkipsComeBackForTheSameTitleAndFilters() {
        val store = CleanStreamSavedSkips(folder.newFolder("saved"))
        store.save("tt0000001", "{\"nudity\":\"high\"}", "{\"skips\":[]}")
        assertEquals("{\"skips\":[]}", store.load("tt0000001", "{\"nudity\":\"high\"}")?.body)
        // Other filter levels or another title: nothing saved
        assertNull(store.load("tt0000001", "{\"nudity\":\"low\"}"))
        assertNull(store.load("tt0000002", "{\"nudity\":\"high\"}"))
    }

    @Test
    fun savingAgainReplacesTheOldCopy() {
        val store = CleanStreamSavedSkips(folder.newFolder("saved"))
        store.save("tt0000001:1:2", "f", "old")
        store.save("tt0000001:1:2", "f", "new")
        assertEquals("new", store.load("tt0000001:1:2", "f")?.body)
    }

    @Test
    fun onlyTheNewestTitlesAreKept() {
        val dir = folder.newFolder("saved")
        val store = CleanStreamSavedSkips(dir, maxEntries = 3)
        for (i in 1..5) {
            store.save("tt$i", "f", "body $i")
            // Make each file clearly newer than the last
            java.io.File(dir, CleanStreamSavedSkips.fileName("tt$i", "f")).setLastModified(1_000_000L * i)
        }
        store.save("tt6", "f", "body 6")
        assertEquals(3, dir.listFiles { f -> f.name.endsWith(".json") }!!.size)
        assertNull(store.load("tt1", "f"))
        assertNotNull(store.load("tt6", "f"))
    }

    @Test
    fun fileNamesAreSafe() {
        val name = CleanStreamSavedSkips.fileName("tt1234567:1:2", "{\"a\":\"b\"}")
        assertTrue(name.matches(Regex("^[0-9a-f]{40}\\.json$")))
    }

    // --- Overlapping and back-to-back scenes -------------------------------

    @Test
    fun aSceneToSkipWinsOverAWordMuteAtTheSameMoment() {
        // A confirmed word mute listed before an overlapping unconfirmed nudity scene
        val word = CleanSkip(startMs = 12_000, endMs = 13_000, channel = "audio", label = "Language")
        val list = CleanStreamRules.candidates(true, listOf(word), listOf(scene))
        assertEquals(scene, CleanStreamRules.activeScene(12_500, list, 0, 1_000, 300))
        // ...and the word is still found as a mute
        assertEquals(word, CleanStreamRules.activeMute(12_500, list, 0, 1_000, 300))
        assertNull(CleanStreamRules.activeMute(15_000, list, 0, 1_000, 300))
    }

    @Test
    fun aSkipJumpsPastScenesThatFollowStraightAway() {
        val next = CleanSkip(startMs = 20_500, endMs = 25_000, channel = "both", label = "Sex")
        val later = CleanSkip(startMs = 60_000, endMs = 70_000, channel = "both", label = "Violence")
        val list = listOf(scene, next, later)
        // Lands after "next", not inside it, and stops before the later scene
        assertEquals(26_050L, CleanStreamRules.skipTargetThrough(scene, list, 0, 1_000, 300, durationMs = 0))
        // A word mute right after a scene is muted, not jumped over
        val word = CleanSkip(startMs = 20_500, endMs = 22_000, channel = "audio", label = "Language")
        assertEquals(21_050L, CleanStreamRules.skipTargetThrough(scene, listOf(scene, word), 0, 1_000, 300, durationMs = 0))
        // Never past the end of the video
        assertEquals(24_000L, CleanStreamRules.skipTargetThrough(scene, list, 0, 1_000, 300, durationMs = 24_000))
    }

    @Test
    fun scrubPreviewFramesFromAFlaggedSceneAreHidden() {
        val word = CleanSkip(startMs = 50_000, endMs = 51_000, channel = "audio", label = "Language")
        val list = listOf(scene, word)
        // Overlapping the scene, or its 1 s safety margin
        assertTrue(CleanStreamRules.hidesPreviewFrame(14_000, 16_000, list, 0, 1_000))
        assertTrue(CleanStreamRules.hidesPreviewFrame(7_000, 9_500, list, 0, 1_000))
        assertTrue(CleanStreamRules.hidesPreviewFrame(20_500, 22_000, list, 0, 1_000))
        // Clear of it
        assertFalse(CleanStreamRules.hidesPreviewFrame(5_000, 8_000, list, 0, 1_000))
        assertFalse(CleanStreamRules.hidesPreviewFrame(21_000, 25_000, list, 0, 1_000))
        // A word mute shows nothing, and a scene the viewer turned off is not hidden
        assertFalse(CleanStreamRules.hidesPreviewFrame(50_000, 51_000, list, 0, 1_000))
        assertFalse(CleanStreamRules.hidesPreviewFrame(14_000, 16_000, list, 0, 1_000, isDisabled = { it == scene }))
        // The viewer's timing adjustment moves the scene
        assertFalse(CleanStreamRules.hidesPreviewFrame(10_000, 12_000, list, 5_000, 0))
        assertTrue(CleanStreamRules.hidesPreviewFrame(16_000, 17_000, list, 5_000, 0))
    }

    @Test
    fun childrenSkipOneViewersMarkOnlyOnceAgreed() {
        val viewersMark = CleanSkip(startMs = 60_000, endMs = 300_000, channel = "both", label = "Kissing", forChildren = false)
        val viewersWord = CleanSkip(startMs = 70_000, endMs = 71_000, channel = "audio", label = "Language", forChildren = false)
        val disputed = CleanSkip(startMs = 80_000, endMs = 90_000, channel = "both", label = "Nudity", disputed = true)
        val list = CleanStreamRules.candidates(true, listOf(scene), listOf(unconfirmedScene, viewersMark, viewersWord, disputed))
        // Imported unconfirmed scenes and disputed ones are still skipped; a lone viewer's mark is not,
        // but its word mute still applies
        assertEquals(listOf(scene, unconfirmedScene, viewersWord, disputed), list)
    }

    @Test fun cardAsksOnlyAboutChosenKinds() {
        val kiss = CleanSkip(startMs = 0, endMs = 1000, channel = "both", label = "kiss", category = "sex", severity = "low")
        val sex = kiss.copy(severity = "high")
        val word = kiss.copy(channel = "audio", category = "language")
        val other = kiss.copy(category = "scene", severity = "")
        val ask = setOf("KISSING")
        org.junit.Assert.assertTrue(CleanStreamRules.asks(kiss, ask, profileAsks = false))
        org.junit.Assert.assertFalse(CleanStreamRules.asks(sex, ask, profileAsks = true))
        org.junit.Assert.assertFalse(CleanStreamRules.asks(word, setOf("LANGUAGE"), profileAsks = true))
        org.junit.Assert.assertTrue(CleanStreamRules.asks(other, emptySet(), profileAsks = true))
        org.junit.Assert.assertFalse(CleanStreamRules.asks(other, emptySet(), profileAsks = false))
    }
}
