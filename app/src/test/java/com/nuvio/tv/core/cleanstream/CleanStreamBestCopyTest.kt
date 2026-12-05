package com.nuvio.tv.core.cleanstream

import com.nuvio.tv.core.cleanstream.CleanStreamBestCopy.Candidate
import com.nuvio.tv.core.cleanstream.CleanStreamBestCopy.Caps
import com.nuvio.tv.core.cleanstream.CleanStreamBestCopy.MarkedCopy
import com.nuvio.tv.core.cleanstream.CleanStreamBestCopy.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanStreamBestCopyTest {
    private val gb = 1_000_000_000L
    private val uhdTv = Caps(maxHeight = 2160, hevc4k = true, hdr10 = true, dolbyVision = true)
    private val hdTv = Caps(maxHeight = 1080)

    private val remux4k = Candidate("Film.2021.2160p.UHD.BluRay.REMUX.DV.HDR.HEVC-FGT 💾 60 GB", null)
    private val web4k = Candidate("Film.2021.2160p.WEB-DL.DV.HDR.H265-FLUX 💾 18 GB", null)
    private val web1080 = Candidate("Film.2021.1080p.WEB-DL.H264-NTb 💾 6.2 GB", null)
    private val bluray1080 = Candidate("Film 2021 1080p BluRay x264-SPARKS", 10 * gb)

    @Test fun readsTheRelease() {
        val r = CleanStreamBestCopy.describe(web4k)
        assertEquals(2160, r.height)
        assertTrue(r.dolbyVision && r.hdr && r.hevc)
        assertEquals(18 * gb, r.sizeBytes)
        assertEquals(6_200_000_000L, CleanStreamBestCopy.describe(web1080).sizeBytes)
    }

    @Test fun fastInternetOnA4kTvGetsA4kCopyThatFits() {
        // 60 GB over 2 h needs ~67 Mbps: too much for 50 Mbps; 18 GB needs ~20
        val pick = CleanStreamBestCopy.pick(listOf(remux4k, web4k, web1080), emptyList(), uhdTv, 50.0, 120)!!
        assertEquals(1, pick.index)
        assertTrue(Reason.UHD in pick.reasons)
        assertTrue(Reason.DOLBY_VISION in pick.reasons)
        assertTrue(Reason.FITS_INTERNET in pick.reasons)
    }

    @Test fun anHdTvGets1080p() {
        val pick = CleanStreamBestCopy.pick(listOf(remux4k, web4k, web1080), emptyList(), hdTv, 100.0, 120)!!
        assertEquals(2, pick.index)
        assertTrue(Reason.FULL_HD in pick.reasons)
    }

    @Test fun slowInternetGetsTheSmallCopy() {
        val pick = CleanStreamBestCopy.pick(listOf(remux4k, web4k, web1080), emptyList(), uhdTv, 12.0, 120)!!
        assertEquals(2, pick.index)
    }

    @Test fun theMarkedCopyWinsWhenItCanPlay() {
        val marked = listOf(MarkedCopy("Film 2021 1080p BluRay x264-SPARKS.mkv", 10 * gb, byEditor = true))
        val pick = CleanStreamBestCopy.pick(listOf(web4k, bluray1080, web1080), marked, uhdTv, 50.0, 120)!!
        assertEquals(1, pick.index)
        assertEquals(Reason.MARKED_EXACT, pick.reasons.first())
    }

    @Test fun sameReleaseNameCountsWithoutTheSize() {
        val marked = listOf(MarkedCopy("Film.2021.1080p.WEB-DL.H264-NTb.mkv", null, byEditor = false))
        val pick = CleanStreamBestCopy.pick(listOf(web4k, web1080), marked, uhdTv, 50.0, 120)!!
        assertEquals(1, pick.index)
        assertTrue(Reason.MARKED_RELEASE in pick.reasons)
    }

    @Test fun theMarkedCopyLosesWhenTheInternetIsTooSlow() {
        val marked = listOf(MarkedCopy("Film.2021.2160p.UHD.BluRay.REMUX.DV.HDR.HEVC-FGT", 60 * gb, byEditor = true))
        val pick = CleanStreamBestCopy.pick(listOf(remux4k, web1080), marked, uhdTv, 10.0, 120)!!
        assertEquals(1, pick.index)
    }

    @Test fun dolbyVisionOnlyIsAvoidedWithoutSupport() {
        val dvOnly = Candidate("Film.2021.2160p.WEB-DL.DV.H265-X 💾 15 GB", null)
        val hdr = Candidate("Film.2021.2160p.WEB-DL.HDR.H265-Y 💾 15 GB", null)
        val tv = Caps(maxHeight = 2160, hevc4k = true, hdr10 = true, dolbyVision = false)
        assertEquals(1, CleanStreamBestCopy.pick(listOf(dvOnly, hdr), emptyList(), tv, 80.0, 120)!!.index)
    }

    @Test fun nothingToChooseFromGivesNoTag() {
        assertNull(CleanStreamBestCopy.pick(listOf(web1080), emptyList(), uhdTv, 50.0, 120))
    }
}
