package com.obdreader.app.ui

import androidx.annotation.StyleRes
import com.obdreader.app.R

/**
 * The styles a user can pick: seven livery colourways, plus nine layouts of their own. Six of
 * those have a light (day) and a dark (night) look; Atomic gauges and the two Field units keep
 * one look by day and by night, as George chose (2.5.34).
 */
object AppThemes {

    data class AppTheme(
        val id: String,
        val name: String,
        val description: String,
        @StyleRes val style: Int,
        /** True for the styles with a layout of their own (all but the liveries), which change the dashboard's layout too. */
        val ownLayout: Boolean = false,
        /** True for the light looks, made for daylight (Pit lane, Rally stage and the day looks). */
        val light: Boolean = false,
        /** The dashboard layout it uses: "livery" for the seven livery colourways, else the layout's own name. */
        val layout: String = "livery",
    )

    val ALL: List<AppTheme> = listOf(
        AppTheme("asphalt", "Asphalt", "Signal orange and white stripes on dark tarmac grey.", R.style.Theme_ObdReader),
        AppTheme("endurance", "Endurance", "Night-race navy with yellow, like a Le Mans prototype after dark.", R.style.Theme_ObdReader_Endurance),
        AppTheme("kerb", "Kerb", "Red and white kerb stripes, straight off the apex of a corner.", R.style.Theme_ObdReader_Kerb),
        AppTheme("pitlane", "Pit lane", "A light livery in black and race red. Easiest to read in sunlight.", R.style.Theme_ObdReader_Pitlane, light = true),
        AppTheme("drift", "Drift", "Hot pink and teal, from the drift and street scene.", R.style.Theme_ObdReader_Drift),
        AppTheme("apex", "Apex", "Volt yellow on carbon black with sharp, raked edges.", R.style.Theme_ObdReader_Apex),
        AppTheme("british", "British racing", "Cream and gold on British racing green, like a classic sports racer.", R.style.Theme_ObdReader_British),
        AppTheme(
            "telemetry", "Race telemetry",
            "A data-logger screen: shift lights, big numbers and a live 30-second trace for every reading.",
            R.style.Theme_ObdReader_Telemetry, ownLayout = true, layout = "telemetry",
        ),
        AppTheme(
            "telemetry_day", "Race telemetry day",
            "Race telemetry on a white screen, easy to read in bright sun.",
            R.style.Theme_ObdReader_Telemetry_Day, ownLayout = true, light = true, layout = "telemetry",
        ),
        AppTheme(
            "cockpit", "Digital cockpit",
            "Calm and premium, like a modern EV: one big speed in a glowing ring, on layered glass.",
            R.style.Theme_ObdReader_Cockpit, ownLayout = true, layout = "cockpit",
        ),
        AppTheme(
            "cockpit_day", "Digital cockpit day",
            "Digital cockpit in daylight: frosted glass over a pale sky blue.",
            R.style.Theme_ObdReader_Cockpit_Day, ownLayout = true, light = true, layout = "cockpit",
        ),
        AppTheme(
            "cyberpunk", "Cyberpunk",
            "A neon heads-up display: a climbing rev bar, glitch-split speed digits and glowing readouts on night-city black.",
            R.style.Theme_ObdReader_Cyberpunk, ownLayout = true, layout = "cyberpunk",
        ),
        AppTheme(
            "cyberpunk_day", "Cyberpunk day",
            "Cyberpunk by day: the neon printed in deep ink on a pale, washed-out city.",
            R.style.Theme_ObdReader_Cyberpunk_Day, ownLayout = true, light = true, layout = "cyberpunk",
        ),
        AppTheme(
            "retro", "Retro digital",
            "An 80s digital dash in glowing teal: a stepped bar-graph rev counter and big glowing digits.",
            R.style.Theme_ObdReader_Retro, ownLayout = true, layout = "retro",
        ),
        AppTheme(
            "retro_day", "Retro digital day",
            "Retro digital as an unlit LCD: dark digits on grey-green glass, like a calculator in the sun.",
            R.style.Theme_ObdReader_Retro_Day, ownLayout = true, light = true, layout = "retro",
        ),
        AppTheme(
            "rally", "Rally stage",
            "Paper white, black and safety orange, like a co-driver's board. Chunky numbers, easy to read in sun.",
            R.style.Theme_ObdReader_Rally, ownLayout = true, light = true, layout = "rally",
        ),
        AppTheme(
            "rally_night", "Rally stage night",
            "Rally stage after dark: paper-white numbers on a black board.",
            R.style.Theme_ObdReader_Rally_Night, ownLayout = true, light = false, layout = "rally",
        ),
        AppTheme(
            "hairline", "Hairline",
            "Fine lines on black, like a watch face: a hairline rev dial round one big, thin speed.",
            R.style.Theme_ObdReader_Hairline, ownLayout = true, layout = "hairline",
        ),
        AppTheme(
            "hairline_day", "Hairline day",
            "Hairline on a white watch face: fine black lines and one big, thin speed.",
            R.style.Theme_ObdReader_Hairline_Day, ownLayout = true, light = true, layout = "hairline",
        ),
        AppTheme(
            "atomic", "Atomic gauges",
            "1950s dials in cream and teal: an atom behind the speed needle, the speed in glowing number tubes and a glass rev tube.",
            R.style.Theme_ObdReader_Atomic, ownLayout = true, layout = "atomic",
        ),
        AppTheme(
            "fieldunit", "Field unit",
            "A rugged wrist computer with an amber screen: the speed in a ring of rev segments, a reading in each corner.",
            R.style.Theme_ObdReader_FieldUnit, ownLayout = true, layout = "fieldunit",
        ),
        AppTheme(
            "fieldunit2", "Field unit Mk II",
            "The wrist computer with a green screen: a needle speed dial, and your readings as a list with level bars.",
            R.style.Theme_ObdReader_FieldUnit2, ownLayout = true, layout = "fieldunit2",
        ),
    )

    /** A dashboard layout, as the Style sheet lists it: its looks are the styles with this [id] as their layout. */
    data class Layout(val id: String, val name: String, val description: String, val isNew: Boolean = false)

    /** The layouts in the order the Style sheet shows them. */
    val LAYOUTS: List<Layout> = listOf(
        Layout("livery", "Classic", "A big rev dial and readings, in seven liveries."),
        Layout("telemetry", "Race telemetry", "Shift lights, big numbers and a live 30-second trace for every reading."),
        Layout("cockpit", "Digital cockpit", "Calm and premium, like a modern EV: one big speed in a glowing ring."),
        Layout("cyberpunk", "Cyberpunk", "A neon heads-up display with glitch-split speed digits."),
        Layout("retro", "Retro digital", "An 80s digital dash: a stepped rev bar and big glowing digits."),
        Layout("rally", "Rally stage", "Like a co-driver's board: chunky numbers, easy to read in sun."),
        Layout("hairline", "Hairline", "Fine lines like a watch face, round one big, thin speed."),
        Layout("atomic", "Atomic gauges", "1950s dials: an atom behind the needle, number tubes and a rev tube.", isNew = true),
        Layout("fieldunit", "Field unit", "A rugged wrist computer: an amber screen with a ring of rev segments.", isNew = true),
        Layout("fieldunit2", "Field unit Mk II", "The wrist computer with a green screen, a needle dial and a readings list.", isNew = true),
    )

    /** Themes from earlier versions, mapped to their closest new style. */
    private val OLD = mapOf(
        "midnight" to "asphalt", "racing" to "asphalt", "daylight" to "pitlane", "lcd" to "drift",
    )

    fun byId(id: String?): AppTheme {
        val key = OLD[id] ?: id
        return ALL.firstOrNull { it.id == key } ?: ALL.first()
    }

    /**
     * [theme]'s layout in the light (day) or dark (night) look: [theme] itself if it already is
     * one; else the layout's other look (for the livery colourways, Pit lane by day, Asphalt by night).
     * A layout with only one look (Atomic gauges, the Field units) uses it for both.
     */
    fun look(theme: AppTheme, light: Boolean): AppTheme =
        if (theme.light == light) theme else ALL.firstOrNull { it.layout == theme.layout && it.light == light } ?: theme

    /**
     * The day and night styles to switch between, always in one layout, so day and night only
     * change the colours, never the layout (it switched layout mid-drive before 2.5.28).
     *
     * The layout is the one [chosen] (the style last picked) has, if the day or night style has
     * it too; otherwise the night style's, then the day style's. A day or night style in another
     * layout is replaced by that layout's own day or night look.
     */
    fun dayNightPair(chosen: String?, day: String?, night: String?): Pair<AppTheme, AppTheme> {
        val d = day?.let { byId(it) }
        val n = night?.let { byId(it) }
        val c = chosen?.let { byId(it) }
        val anchor = listOfNotNull(c, n, d).firstOrNull { a -> a.layout == d?.layout || a.layout == n?.layout } ?: c ?: n ?: d ?: ALL.first()
        return (d?.takeIf { it.layout == anchor.layout } ?: look(anchor, light = true)) to
            (n?.takeIf { it.layout == anchor.layout } ?: look(anchor, light = false))
    }
}
