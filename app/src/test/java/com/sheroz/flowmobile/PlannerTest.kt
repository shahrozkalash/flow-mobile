package com.sheroz.flowmobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private fun words(s: String) = s.split(Regex("\\s+")).count { it.isNotBlank() }

    @Test fun fiveShotsFitFreeDay() {
        val p = Planner.plan("a mountain village boy", "boy, red jacket", "cinematic", "9:16")
        assertEquals(5, p.shots.size)
        assertEquals(50, p.totalCredits)
        assertEquals(40, p.totalSeconds)
        assertTrue(p.shots.all { "red jacket" in it.videoPrompt && "red jacket" in it.imagePrompt })
    }

    @Test fun statusCycle() {
        assertEquals("copied", Planner.nextStatus("planned"))
        assertEquals("failed", Planner.nextStatus("downloaded"))
        assertEquals("planned", Planner.nextStatus("failed"))
        assertEquals("planned", Planner.nextStatus("bogus"))
    }

    @Test fun defaultsAndAspect() {
        assertEquals(5, Planner.plan("").shots.size)
        assertEquals("9:16", Planner.plan("x", aspect = "4:3").aspect)
        assertEquals("sci-fi", Planner.detectGenre("a robot on a planet"))
    }

    @Test fun detailedHumanScript() {
        val topics = listOf(
            "a monkey who steals a phone in a busy market",
            "a boy from a mountain village who wants to fly",
            "a bus driver in the city at night",
            "a river in the forest after rain",
            "a small robot who learns to cook",
            "a man who keeps missing the same chair"
        )
        for (topic in topics) {
            val p = Planner.plan(topic, "young monkey, brown fur, torn left ear", "cinematic, warm natural light", "9:16")
            assertTrue("$topic script too short: ${words(p.script)}", words(p.script) >= 700)
            assertTrue(p.title.isNotBlank() && p.logline.isNotBlank() && p.bible.isNotBlank())
            assertTrue("CONTINUITY BIBLE:" in p.bible)
            assertTrue("PLACE:" in p.bible && "SOUND WORLD:" in p.bible && "THEME, PLAINLY:" in p.bible)
            for (shot in p.shots) {
                assertTrue(shot.dialogue.isNotEmpty())
                assertTrue("0-2s:" in shot.script && "2-5s:" in shot.script && "5-8s:" in shot.script)
                assertTrue("Continuity IN:" in shot.script && "Continuity OUT:" in shot.script)
                assertTrue("Camera:" in shot.script)
                val promptWords = words(shot.videoPrompt)
                assertTrue("$topic shot ${shot.index} prompt $promptWords words",
                    promptWords in 110..200)
            }
            val lower = p.script.lowercase()
            for (phrase in Planner.BANNED_PHRASES) {
                assertTrue("$topic banned phrase: $phrase", phrase !in lower)
            }
            val allDialogue = p.shots.flatMap { it.dialogue }.joinToString(" ") { it.line }
            assertTrue("$topic dialogue needs contractions",
                listOf("n't", "'s", "'ll", "'re", "'ve", "'m").any { it in allDialogue })
        }
    }

    @Test fun continuityChainVerbatim() {
        val p = Planner.plan("a boy from a mountain village who wants to fly",
            "12-year-old boy, red jacket, short black hair, scuffed black shoes",
            "cinematic, cold morning light, realistic", "9:16")
        for (i in 0 until p.shots.lastIndex) {
            assertTrue(p.shots[i].continuityOut.isNotBlank())
            assertEquals(p.shots[i].continuityOut, p.shots[i + 1].continuityIn)
        }
        assertTrue(p.shots.all {
            "red jacket" in it.imagePrompt && "red jacket" in it.videoPrompt &&
                "cinematic, cold morning light, realistic" in it.videoPrompt
        })
    }

    @Test fun slotEngineTopicDrivesScript() {
        // Deep-audit C5 regression: previously haveli->tea drama,
        // cricket->paper plane, "cook"/"cricket"/"haveli" 0 times.
        val haveli = Planner.plan(
            "a haunted haveli at night, a girl hears a door open upstairs",
            "girl, yellow shalwar kameez, long black braid", "cinematic, night", "9:16")
        assertEquals("horror", haveli.kind)
        assertTrue(haveli.script.lowercase().split("haveli").size - 1 >= 5)
        assertTrue(haveli.shots.all { "haveli" in it.script.lowercase() })
        val cricket = Planner.plan(
            "a cricket final, last over, a young batsman needs six runs",
            "young batsman, green shirt", "cinematic, afternoon", "9:16")
        assertEquals("sports", cricket.kind)
        assertTrue(cricket.script.lowercase().split("cricket").size - 1 >= 5)
        val robot = Planner.plan("a small robot who learns to cook",
            "small robot, dented white shell", "cinematic, kitchen light", "9:16")
        assertTrue(robot.script.lowercase().split("cook").size - 1 >= 5)
        val romance = Planner.plan("two strangers fall in love at a tea stall",
            "man, blue shirt", "cinematic, evening", "9:16")
        assertEquals("romance", romance.kind)
        val urdu = Planner.plan("ek larka jo pahar par chadhna chahta hai",
            "boy, red jacket", "cinematic", "9:16")
        assertTrue("climb" in urdu.script.lowercase())
        assertTrue("mountain" in urdu.script.lowercase())
        // Bible-beat consistency: bible place/prop/time match shot headings.
        for (p in listOf(haveli, cricket, robot, romance, urdu)) {
            assertTrue("PLACE:" in p.bible && "RECURRING PROP:" in p.bible)
            assertTrue(p.shots.all { it.dialogue.isNotEmpty() &&
                it.dialogue[0].line.split(" ").size <= 16 })
        }
    }

    @Test fun anotherVersionReshufflesDeterministically() {
        val a = Planner.plan("a monkey who steals a phone in a busy market",
            "young monkey, brown fur", "cinematic", "9:16", seedOffset = 0)
        val b = Planner.plan("a monkey who steals a phone in a busy market",
            "young monkey, brown fur", "cinematic", "9:16", seedOffset = 1)
        val b2 = Planner.plan("a monkey who steals a phone in a busy market",
            "young monkey, brown fur", "cinematic", "9:16", seedOffset = 1)
        assertNotEquals(a.script, b.script)
        assertEquals(b.script, b2.script)
        assertEquals(1, b.seedOffset)
    }

    @Test fun seededDeterminismAndVariation() {
        val a = Planner.plan("a monkey who steals a phone in a busy market",
            "young monkey, brown fur", "cinematic", "9:16")
        val b = Planner.plan("a monkey who steals a phone in a busy market",
            "young monkey, brown fur", "cinematic", "9:16")
        assertEquals(a.script, b.script)
        val c = Planner.plan("a bus driver in the city at night",
            "young monkey, brown fur", "cinematic", "9:16")
        assertNotEquals(a.script, c.script)
        val animalLines = a.shots.flatMap { it.dialogue }.map { it.line }.toSet()
        val cityLines = c.shots.flatMap { it.dialogue }.map { it.line }.toSet()
        assertTrue(animalLines.intersect(cityLines).size < animalLines.size)
    }
}
