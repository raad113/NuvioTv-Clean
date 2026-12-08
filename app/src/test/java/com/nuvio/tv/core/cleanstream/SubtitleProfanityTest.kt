package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleProfanityTest {

    private val srt = """
        1
        00:00:01,000 --> 00:00:03,500
        Good morning, everyone.

        2
        00:01:02,250 --> 00:01:04,000
        <i>What the fuck is that?</i>

        3
        00:01:10,000 --> 00:01:12,000
        I grew up in Scunthorpe.

        4
        01:02:03,004 --> 01:02:05,000
        يا شرموط
    """.trimIndent()

    @Test
    fun parsesSrtTimes() {
        val cues = SubtitleProfanity.parseCues(srt)
        assertEquals(4, cues.size)
        assertEquals(62_250L, cues[1].startMs)
        assertEquals(64_000L, cues[1].endMs)
        assertEquals(3_723_004L, cues[3].startMs)
    }

    @Test
    fun parsesWebVtt() {
        val vtt = "WEBVTT\n\n00:05.000 --> 00:07.500\nOh shit!\n"
        val cues = SubtitleProfanity.parseCues(vtt)
        assertEquals(1, cues.size)
        assertEquals(5_000L, cues[0].startMs)
        assertEquals(1, SubtitleProfanity.findMutes(cues, "").size)
    }

    @Test
    fun findsEnglishAndArabicWithoutFalseMatches() {
        val mutes = SubtitleProfanity.findMutes(SubtitleProfanity.parseCues(srt), "")
        // the English line and the Arabic line, but not "Scunthorpe" or the greeting
        assertEquals(listOf(62_250L, 3_723_004L), mutes.map { it.startMs })
        assertTrue(mutes.all { it.channel == "audio" })
    }

    @Test
    fun customWordsAreWholeWords() {
        val cues = SubtitleProfanity.parseCues("1\n00:00:01,000 --> 00:00:02,000\nOh darn it\n\n2\n00:00:03,000 --> 00:00:04,000\nDarnell is here\n")
        val mutes = SubtitleProfanity.findMutes(cues, "darn, heck")
        assertEquals(1, mutes.size)
        assertEquals(1_000L, mutes[0].startMs)
        assertFalse(SubtitleProfanity.buildPattern("").matcher("hello there").find())
    }

    @Test
    fun findsWordsHiddenWithStarsAndGodDamnAsTwoWords() {
        fun mutes(line: String) = SubtitleProfanity.findMutes(listOf(SubtitleProfanity.Cue(0, 1_000, line)), "").size
        assertEquals(1, mutes("What the f*** is that?"))
        assertEquals(1, mutes("Oh, sh*t."))
        assertEquals(1, mutes("You motherf***er!"))
        assertEquals(1, mutes("God damn it."))
        assertEquals(1, mutes("God-damn it."))
        // Sound notes and ordinary words are left alone
        assertEquals(0, mutes("*sighs* Good night, Dan."))
        assertEquals(0, mutes("God, Dan, you scared me."))
    }

    @Test
    fun arabicSubtitleWordsForEnglishSwearing() {
        fun hit(text: String) = SubtitleProfanity.findMutes(
            listOf(SubtitleProfanity.Cue(0, 1_000, text)), "",
        ).isNotEmpty()
        assertTrue(hit("تباً لك!"))
        assertTrue(hit("اللعنة، لقد تأخرنا"))
        assertTrue(hit("أيها الوغد"))
        assertTrue(hit("يا ابن العاهرة"))
        assertFalse(hit("تبارك الله"))
        assertFalse(hit("مرحباً بك"))
    }

    /** Android's regex engine throws on UNICODE_CHARACTER_CLASS (nothing was muted on TVs). */
    @Test
    fun patternWorksOnAndroid() {
        val flags = SubtitleProfanity.buildPattern("").flags()
        assertEquals(0, flags and java.util.regex.Pattern.UNICODE_CHARACTER_CLASS)
    }

    @Test
    fun wordsHiddenWithDashes() {
        fun hit(text: String) = SubtitleProfanity.findMutes(listOf(SubtitleProfanity.Cue(0, 1_000, text)), "").isNotEmpty()
        assertTrue(hit("F--- off!"))
        assertTrue(hit("Get out, sh--."))
        assertFalse(hit("I was-- I was going to say"))
        assertFalse(hit("Wait -- what?"))
    }

    // One mute per word, about a second around it (December 2026: the whole line was muted)
    private fun mutesOf(start: Long, end: Long, text: String) =
        SubtitleProfanity.findMutes(listOf(SubtitleProfanity.Cue(start, end, text)), "")

    @Test
    fun wordAtEndOfLongLineIsMutedNearTheEnd() {
        val mutes = mutesOf(0, 5_000, "Well, I have to say that was really fucking good")
        assertEquals(1, mutes.size)
        assertTrue(mutes[0].startMs >= 3_000)
        assertTrue(mutes[0].endMs <= 5_000)
    }

    @Test
    fun twoWordsFarApartGiveTwoMutes() {
        assertEquals(2, mutesOf(0, 6_000, "Shit, I told you this a hundred times already, you bastard").size)
    }

    @Test
    fun shortLineIsMutedWhole() {
        val mutes = mutesOf(1_000, 2_800, "Oh shit, run!")
        assertEquals(listOf(1_000L to 2_800L), mutes.map { it.startMs to it.endMs })
    }

    @Test
    fun secondSpeakerWordIsMutedLate() {
        val mutes = mutesOf(0, 4_000, "- Are you coming with us tonight? - No, fuck off.")
        assertEquals(1, mutes.size)
        assertTrue(mutes[0].startMs >= 2_000)
    }

    @Test
    fun mutesStayInsideTheirLine() {
        val cues = listOf(
            SubtitleProfanity.Cue(0, 5_000, "Well, I have to say that was really fucking good"),
            SubtitleProfanity.Cue(10_000, 16_000, "Shit, I told you this a hundred times already, you bastard"),
            SubtitleProfanity.Cue(20_000, 23_000, "Fuck!"),
            SubtitleProfanity.Cue(30_000, 34_000, "What the f***ing hell were you thinking?"),
            SubtitleProfanity.Cue(40_000, 44_000, "قلت لك ألف مرة يا وغد"),
        )
        val mutes = SubtitleProfanity.findMutes(cues, "")
        assertEquals(6, mutes.size)
        mutes.forEach { m ->
            val cue = cues.first { m.startMs >= it.startMs && m.startMs < it.endMs }
            assertTrue(m.endMs <= cue.endMs)
            assertTrue(m.endMs - m.startMs >= 700)
        }
    }
}
