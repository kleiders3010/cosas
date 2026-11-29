package com.jurisgames.raices.desktop

import com.jurisgames.raices.core.RelativeItem
import com.jurisgames.raices.ui.Lang
import com.jurisgames.raices.ui.ancestorWord
import com.jurisgames.raices.ui.birthdaysToday
import com.jurisgames.raices.ui.lifeLine
import com.jurisgames.raices.ui.turnsOn
import com.jurisgames.raices.ui.whenText
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** How the tree says dates, lives, relations and birthdays, in English and Spanish. */
class TreeWordsTest {
    private var was = false

    @Before
    fun english() { was = Lang.spanish; Lang.spanish = false }

    @After
    fun back() { Lang.spanish = was }

    private fun p(born: String = "", died: String = "", dead: Boolean = false) =
        RelativeItem("x", "Rosa", "Pérez", "f", born, "", died, "", dead, "", "", 0uL, 0uL)

    @Test
    fun datesSayWhatIsKnown() {
        check(whenText("") == "") // pinned: the wording decided for Raíces 1.0
        check(whenText("1950") == "1950") // pinned: the wording decided for Raíces 1.0
        check(whenText("~1950") == "about 1950") { whenText("~1950") } // pinned: "~" = about (core clean_when)
        check(whenText("1950-03") == "Mar 1950") { whenText("1950-03") } // pinned: the wording decided for Raíces 1.0
        check(whenText("1950-03-14") == "Mar 14, 1950") { whenText("1950-03-14") } // pinned: the wording decided for Raíces 1.0
        Lang.spanish = true
        check(whenText("1950-03-14") == "14 mar 1950") { whenText("1950-03-14") } // pinned: day first, no dot after the month
        check(whenText("~1950") == "hacia 1950") { whenText("~1950") } // pinned: the wording decided for Raíces 1.0
    }

    @Test
    fun aLifeLineShowsYearsOrTheCross() {
        check(lifeLine(p()) == "") // pinned: the wording decided for Raíces 1.0
        check(lifeLine(p(born = "1950-03-14")) == "1950") // pinned: the wording decided for Raíces 1.0
        check(lifeLine(p(born = "1950", died = "2010-01")) == "1950 – 2010") // pinned: the wording decided for Raíces 1.0
        check(lifeLine(p(died = "2010")) == "? – 2010") // pinned: the wording decided for Raíces 1.0
        check(lifeLine(p(born = "~1880", dead = true)) == "~1880 – †") // pinned: the wording decided for Raíces 1.0
        check(lifeLine(p(dead = true)) == "†") // pinned: died, no dates known
    }

    @Test
    fun ancestorsAreNamedByTheirLine() {
        check(ancestorWord(2) == "Father" && ancestorWord(3) == "Mother") // pinned: Ahnentafel 2n father, 2n+1 mother
        check(ancestorWord(4) == "Father's father" && ancestorWord(5) == "Father's mother") // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(6) == "Mother's father" && ancestorWord(7) == "Mother's mother") // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(9).startsWith("Great-grandmother") && ancestorWord(9).endsWith("father's side")) { ancestorWord(9) } // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(12).endsWith("mother's side")) { ancestorWord(12) } // pinned: the wording decided for Raíces 1.0
    }

    @Test
    fun birthdaysOnlyForTheLivingWithAFullDate() {
        val day = LocalDate.of(2026, 3, 14)
        check(turnsOn(p(born = "1950-03-14"), day) == 76) // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03"), day) == null) { "no day, no birthday" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "~1950-03-14"), day) == null) { "an 'about' date is not a birthday" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03-14", dead = true), day) == null) { "not for those who died" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03-15"), day) == null) // pinned: the wording decided for Raíces 1.0
        check(birthdaysToday(emptyList()) == null) // pinned: the wording decided for Raíces 1.0
        check(birthdaysToday(listOf("Rosa" to 76)) == "Birthday today: Rosa (76)") // pinned: the wording decided for Raíces 1.0
        check(birthdaysToday(listOf("Rosa" to 76, "Sol" to 9)) == "Birthdays today: Rosa (76), Sol (9)") // pinned: the wording decided for Raíces 1.0
    }
}
