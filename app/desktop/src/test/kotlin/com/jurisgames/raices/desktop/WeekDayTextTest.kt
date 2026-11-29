package com.jurisgames.raices.desktop

import com.jurisgames.raices.ui.Lang
import com.jurisgames.raices.ui.weekDayText
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Spanish store shot of 2026-11-29 showed "Lunes 23 nov · 23 nov": a week day's heading said its date twice. */
class WeekDayTextTest {
    @Test
    fun a_day_heading_says_its_date_once() {
        val was = Lang.spanish
        try {
            for (es in listOf(false, true)) {
                Lang.spanish = es
                val today = LocalDate.now()
                for (k in -10L..10L) {
                    val d = today.plusDays(k)
                    val text = weekDayText(d.toString())
                    val day = d.dayOfMonth.toString()
                    val times = Regex("(?<!\\d)$day(?!\\d)").findAll(text).count()
                    assertEquals(1, times, "lang es=$es day $d: '$text'")
                }
                // pinned: relative days still name the date
                val t = weekDayText(today.toString())
                assertTrue(t.contains(" · "), t)
            }
        } finally {
            Lang.spanish = was
        }
    }
}
