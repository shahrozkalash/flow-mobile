package com.sheroz.flowmobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRunTest {
    @Test fun newProjectLabelVariants() {
        for (label in listOf("+ New", "New", "+New", "＋ New", "New project",
            "+ New project", "Create new project", "Start new project")) {
            assertTrue(label, AutoRun.isNewProjectLabel(label))
        }
        for (label in listOf("Edit video", "Animate photo", "Monkey dance", "Newer")) {
            assertFalse(label, AutoRun.isNewProjectLabel(label))
        }
    }

    @Test fun homeDetectedWithoutRecognisedNewLabel() {
        // Sheroz stuck test: home cues present, +New label unknown variant.
        assertTrue(AutoRun.isHomeScreen(
            listOf("Google Flow", "Edit video", "Edit photo", "Animate photo",
                "Projects", "Dec 17, 01:41 PM")))
        assertTrue(AutoRun.isHomeScreen(listOf("Google Flow", "Projects", "New")))
        // Inside a project: filter tabs + Create, no Projects section.
        assertFalse(AutoRun.isHomeScreen(
            listOf("Monkey dance", "All", "Images", "Videos", "Create")))
    }

    @Test fun watchdogFiresOnlyWhenUnchangedPastLimit() {
        assertTrue(AutoRun.watchdogExpired("k", "k", 0L + 1L, 40_000L))
        assertFalse(AutoRun.watchdogExpired("k2", "k", 1L, 40_000L))
        assertFalse(AutoRun.watchdogExpired("k", "k", 20_000L, 40_000L))
        assertFalse(AutoRun.watchdogExpired("k", "k", 0L, 999_999L))
    }

    @Test fun armSummaryMatchesTogglesAndOneShot() {
        val on = AutoRun.armSummary(1, listOf(1), "9:16",
            continuityMode = true, imageCreditsConfirmed = true,
            useCurrentProject = true)
        assertTrue(on.contains("Test 1 shot"))
        assertTrue(on.contains("up to 10"))
        assertTrue(on.contains("Use current project ON"))
        assertTrue(on.contains("still taps + New"))
        assertTrue(on.contains("Image credits ALLOWED"))
        val off = AutoRun.armSummary(5, listOf(1, 2, 3, 4, 5), "16:9",
            continuityMode = false, imageCreditsConfirmed = false,
            useCurrentProject = false)
        assertTrue(off.contains("up to 50"))
        assertTrue(off.contains("Use current project OFF"))
        assertTrue(off.contains("Continuity mode OFF"))
    }

    @Test fun sheetHeaderSplitNodesAndFreeImage() {
        // v0.6.3: header split across nodes must parse; 0 = free
        // image passes even when image credits not confirmed.
        val split = listOf("Generating will use", "0", "AI credits",
            "9:16", "16:9", "x1", "x2", "Nano Banana 3")
        assertEquals(0, AutoRun.parseSettingsHeaderCredits(split, "prompt"))
        assertTrue(AutoRun.isSettingsSheetPresent(split, "prompt"))
        val whole = listOf("Generating will use 0 AI credits", "x1")
        assertEquals(0, AutoRun.parseSettingsHeaderCredits(whole, "prompt"))
        val video = listOf("Generating will use", "10", "AI credits",
            "Veo 3.1 - Lite")
        assertEquals(10, AutoRun.parseSettingsHeaderCredits(video, "prompt"))
        assertTrue(AutoRun.sheetDiagnostics(split)
            .contains("Sheet labels seen:"))
        assertTrue(AutoRun.sheetDiagnostics(split).contains("nano banana"))
    }

    @Test fun combinedLabelCountProof() {
        // Sheroz real sheet labels: segments unexposed, combined
        // label is the only count evidence.
        val sheet = listOf("nano banana 3 x1", "generating will use",
            "0 ai credits", "nano banana 3")
        assertEquals(1, AutoRun.combinedCountProof(sheet))
        assertEquals(4, AutoRun.combinedCountProof(
            listOf("Veo 3.1 - Lite x4", "Generating will use 40 AI credits")))
        assertEquals(1, AutoRun.combinedCountProof(
            listOf("veo 3.1 lite · x1 · 9:16")))
        // Standalone option labels prove nothing about selection.
        assertNull(AutoRun.combinedCountProof(listOf("x1", "x2", "x3", "x4")))
        // Conflicting combined tokens = no proof.
        assertNull(AutoRun.combinedCountProof(
            listOf("nano banana 3 x1", "nano banana 3 x4")))
        assertNull(AutoRun.combinedCountProof(listOf("nano banana 3")))
    }

    @Test fun sheetGeometryImageFiveCellsVideoTwoCells() {
        // 1080x2400, header centre 1400, model centre 1900.
        val img916 = AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 5, 4, AutoRun.SHEET_ROW_ASPECT)!!
        // 9:16 is rightmost of 5: x ~ 4% + 92%*0.9 = 86.8% width.
        assertTrue(img916.x in 900..975)
        assertEquals(1400 + 500 / 3, img916.y)
        val img169 = AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 5, 0, AutoRun.SHEET_ROW_ASPECT)!!
        assertTrue(img169.x in 100..180)
        val vid916 = AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 2, 1, AutoRun.SHEET_ROW_ASPECT)!!
        assertTrue(vid916.x in 760..860)
        val countX1 = AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 4, 0, AutoRun.SHEET_ROW_COUNT)!!
        assertTrue(countX1.x in 140..220)
        assertEquals(1400 + 1000 / 3, countX1.y)
        assertTrue(countX1.diag.contains("cell 1/4"))
    }

    @Test fun sheetGeometryUnsafeRefuses() {
        // Model above header (composer label mistaken for sheet row).
        assertNull(AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 900, 940, 5, 4, AutoRun.SHEET_ROW_ASPECT))
        // Gap too small / header too high / bad cell index.
        assertNull(AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1450, 1490, 5, 4, AutoRun.SHEET_ROW_ASPECT))
        assertNull(AutoRun.sheetSegmentPoint(1080, 2400,
            300, 340, 1880, 1920, 5, 4, AutoRun.SHEET_ROW_ASPECT))
        assertNull(AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 5, 5, AutoRun.SHEET_ROW_ASPECT))
        assertNull(AutoRun.sheetSegmentPoint(1080, 2400,
            1380, 1420, 1880, 1920, 1, 0, AutoRun.SHEET_ROW_COUNT))
    }
}
