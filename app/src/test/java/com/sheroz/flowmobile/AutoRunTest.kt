package com.sheroz.flowmobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
