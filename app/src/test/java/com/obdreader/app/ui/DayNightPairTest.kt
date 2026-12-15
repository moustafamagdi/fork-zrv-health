package com.obdreader.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Day and night switching only changes colours: the day and night styles always share one layout.
 * Before 2.5.28 they could be any two styles, so the dashboard's layout changed mid-drive.
 */
class DayNightPairTest {

    private fun pair(chosen: String?, day: String?, night: String?) =
        AppThemes.dayNightPair(chosen, day, night).let { it.first.id to it.second.id }

    /** Layouts that keep one look by day and by night (George, 2.5.34). */
    private val oneLook = setOf("atomic", "fieldunit", "fieldunit2")

    @Test fun everyLayoutHasADayAndANightLook() {
        for (layout in AppThemes.ALL.map { it.layout }.distinct() - oneLook) {
            val looks = AppThemes.ALL.filter { it.layout == layout }
            assertTrue("$layout has no day look", looks.any { it.light })
            assertTrue("$layout has no night look", looks.any { !it.light })
        }
        // Each layout of its own has exactly its two looks.
        for (layout in AppThemes.ALL.filter { it.ownLayout }.map { it.layout }.distinct()) {
            assertEquals(layout, if (layout in oneLook) 1 else 2, AppThemes.ALL.count { it.layout == layout })
        }
        assertEquals(AppThemes.ALL.size, AppThemes.ALL.map { it.id }.distinct().size)
    }

    @Test fun looksSwapWithinTheLayout() {
        assertEquals("telemetry_day", AppThemes.look(AppThemes.byId("telemetry"), light = true).id)
        assertEquals("telemetry", AppThemes.look(AppThemes.byId("telemetry_day"), light = false).id)
        assertEquals("rally_night", AppThemes.look(AppThemes.byId("rally"), light = false).id)
        assertEquals("rally", AppThemes.look(AppThemes.byId("rally_night"), light = true).id)
        assertEquals("pitlane", AppThemes.look(AppThemes.byId("kerb"), light = true).id)
        assertEquals("asphalt", AppThemes.look(AppThemes.byId("pitlane"), light = false).id)
        // Already the look asked for: itself.
        assertEquals("kerb", AppThemes.look(AppThemes.byId("kerb"), light = false).id)
        assertEquals("cockpit_day", AppThemes.look(AppThemes.byId("cockpit_day"), light = true).id)
    }

    /** The Style sheet lists styles by layout (2.5.34): every style's layout has a row, and every row has styles. */
    @Test fun everyStyleIsInTheStyleList() {
        val rows = AppThemes.LAYOUTS.map { it.id }
        assertEquals(rows.size, rows.distinct().size)
        for (theme in AppThemes.ALL) assertTrue("${theme.id}: no row for ${theme.layout}", theme.layout in rows)
        for (row in rows) assertTrue("$row has no styles", AppThemes.ALL.any { it.layout == row })
        // One look by day and by night: day and night switching keeps it.
        assertEquals("atomic", AppThemes.look(AppThemes.byId("atomic"), light = true).id)
        assertEquals("fieldunit" to "fieldunit", pair("fieldunit", null, null))
        assertEquals("fieldunit2" to "fieldunit2", pair("fieldunit2", "asphalt", "fieldunit2"))
    }

    @Test fun sameLayoutPairsStayAsChosen() {
        assertEquals("pitlane" to "kerb", pair("kerb", "pitlane", "kerb"))
        assertEquals("hairline_day" to "hairline", pair("hairline", "hairline_day", "hairline"))
        // A dark look by day is allowed, if it's the same layout.
        assertEquals("asphalt" to "endurance", pair("asphalt", "asphalt", "endurance"))
    }

    @Test fun mixedLayoutsFromBeforeAreMendedToTheChosenLayout() {
        // The old first-time default for a dark style of its own: Rally stage by day.
        assertEquals("telemetry_day" to "telemetry", pair("telemetry", "rally", "telemetry"))
        assertEquals("cyberpunk_day" to "cyberpunk", pair("cyberpunk", "rally", "cyberpunk"))
        // And for a light style: Asphalt by night.
        assertEquals("pitlane" to "asphalt", pair("pitlane", "pitlane", "asphalt"))
        assertEquals("rally" to "rally_night", pair("rally", "rally", "asphalt"))
        // The style chosen isn't either of them: the night style's layout.
        assertEquals("cockpit_day" to "cockpit", pair("kerb", "telemetry", "cockpit"))
    }

    @Test fun missingStylesFollowTheChosenOne() {
        assertEquals("retro_day" to "retro", pair("retro", null, null))
        assertEquals("pitlane" to "asphalt", pair(null, null, null))
        assertEquals("pitlane" to "drift", pair(null, null, "drift"))
        // Unknown ids (from a newer version, say) fall back to Asphalt's layout.
        assertEquals("asphalt" to "asphalt", pair("nope", "nope", "nope"))
    }
}
