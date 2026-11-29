package com.jurisgames.raices.desktop

import com.jurisgames.raices.core.RelativeItem
import com.jurisgames.raices.ui.Lang
import com.jurisgames.raices.ui.ancestorWord
import com.jurisgames.raices.ui.bloodWord
import com.jurisgames.raices.ui.childSurname
import com.jurisgames.raices.ui.dateProblem
import com.jurisgames.raices.ui.marriedText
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
        RelativeItem("x", "Rosa", "Pérez", "f", born, "", died, "", dead, "", "", "", 0uL, 0uL)

    private fun who(given: String, family: String, sex: String) = RelativeItem(given, given, family, sex, "", "", "", "", false, "", "", "", 0uL, 0uL)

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
        check(lifeLine(p(born = "~1880", dead = true)) == "c. 1880 – ?") { lifeLine(p(born = "~1880", dead = true)) } // pinned: U-R17, words instead of ~ and the cross
        check(lifeLine(p(dead = true)) == "Has died") // pinned: died, no dates known (U-R17)
    }

    @Test
    fun ancestorsAreNamedByTheirLine() {
        check(ancestorWord(2) == "Father" && ancestorWord(3) == "Mother") // pinned: Ahnentafel 2n father, 2n+1 mother
        check(ancestorWord(4) == "Father's father" && ancestorWord(5) == "Father's mother") // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(6) == "Mother's father" && ancestorWord(7) == "Mother's mother") // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(9).startsWith("Great-grandmother") && ancestorWord(9).endsWith("father's side")) { ancestorWord(9) } // pinned: the wording decided for Raíces 1.0
        check(ancestorWord(12).endsWith("mother's side")) { ancestorWord(12) } // pinned: the wording decided for Raíces 1.0
        // U-R1: the person's own sex names them; not said = "Parent", and no side when the line's parent isn't said
        check(ancestorWord(2) { "" } == "Parent") // pinned: U-R1
        check(ancestorWord(5) { if (it == 2L) "" else "f" } == "Grandmother") { ancestorWord(5) { if (it == 2L) "" else "f" } } // pinned: U-R1
        check(ancestorWord(17).startsWith("Great-great-grandmother")) { ancestorWord(17) } // pinned: U-R18, generation 4 has its word
        Lang.spanish = true
        check(ancestorWord(7) == com.jurisgames.raices.ui.ES["Mother's mother"]) { ancestorWord(7) } // the Spanish word comes from the ES table
    }

    @Test
    fun howTwoPeopleAreRelated() {
        check(bloodWord(2, 2, "f") == "first cousin") // pinned: U-R9
        check(bloodWord(3, 3, "m") == "second cousin") // pinned: U-R9
        check(bloodWord(2, 3, "") == "first cousin once removed") { bloodWord(2, 3, "").toString() } // pinned: U-R9
        check(bloodWord(2, 1, "f") == "aunt" && bloodWord(1, 2, "m") == "nephew") // pinned: U-R9
        check(bloodWord(0, 2, "f") == "granddaughter" && bloodWord(3, 0, "") == "great-grandparent") // pinned: U-R9
        check(bloodWord(6, 6, "f") == null) // past third cousins: said in a sentence
        Lang.spanish = true
        check(bloodWord(3, 3, "f") == "prima segunda") // pinned: U-R9 Spanish
        check(bloodWord(3, 1, "m") == "tío abuelo") // pinned: U-R9 Spanish
    }

    @Test
    fun aNewChildsSurname() {
        val mum = who("Laura", "López Fernández", "f")
        val dad = who("Juan", "García Ruiz", "m")
        check(childSurname(mum, dad) == "García Ruiz") // pinned: U-R11, English: the father's surname
        Lang.spanish = true
        check(childSurname(mum, dad) == "García López") { childSurname(mum, dad) } // pinned: U-R11, father's first + mother's first
        check(childSurname(mum, null) == "López") // pinned: one parent known: their first surname, to finish
    }

    @Test
    fun marriedAndDateProblemsInWords() {
        Lang.spanish = true
        check(marriedText("~1950") == "se casaron hacia 1950") { marriedText("~1950") } // pinned: U-R19, not "en hacia"
        check(marriedText("1950-03-14") == "se casaron el 14 mar 1950") { marriedText("1950-03-14") } // pinned: U-R19
        Lang.spanish = false
        check(dateProblem("1950", "13", "") == "Months go from 1 to 12.") // pinned: U-R20
        check(dateProblem("1950", "2", "31") == "That month has 28 days.") // pinned: U-R20
        check(dateProblem("", "3", "") == "Write the year too; day and month are optional.") // pinned: U-R20
        check(dateProblem("1950", "2", "28") == null)
    }

    @Test
    fun birthdaysOnlyForTheLivingWithAFullDate() {
        val day = LocalDate.of(2026, 3, 14)
        check(turnsOn(p(born = "1950-03-14"), day) == 76) // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03"), day) == null) { "no day, no birthday" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "~1950-03-14"), day) == null) { "an 'about' date is not a birthday" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03-14", dead = true), day) == null) { "not for those who died" } // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1950-03-15"), day) == null) // pinned: the wording decided for Raíces 1.0
        check(turnsOn(p(born = "1900-03-14"), day) == null) { "born 126 years ago: not alive (U-R14)" } // pinned: U-R14
        check(birthdaysToday(emptyList()) == null) // pinned: the wording decided for Raíces 1.0
        check(birthdaysToday(listOf("Rosa" to 76)) == "Birthday today: Rosa (76)") // pinned: the wording decided for Raíces 1.0
        check(birthdaysToday(listOf("Rosa" to 76, "Sol" to 9)) == "Birthdays today: Rosa (76), Sol (9)") // pinned: the wording decided for Raíces 1.0
    }
}
