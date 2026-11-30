package com.jurisgames.cosas.desktop

import com.jurisgames.cosas.core.PlaceItem
import com.jurisgames.cosas.core.ThingItem
import com.jurisgames.cosas.ui.BOX_LINK
import com.jurisgames.cosas.ui.Lang
import com.jurisgames.cosas.ui.boxOf
import com.jurisgames.cosas.ui.labelsHtml
import com.jurisgames.cosas.ui.listHtml
import com.jurisgames.cosas.ui.moneyField
import com.jurisgames.cosas.ui.parseMoney
import com.jurisgames.cosas.ui.thingLine
import com.jurisgames.cosas.ui.mergeEdit
import com.jurisgames.cosas.ui.times
import com.jurisgames.cosas.core.ThingDraft
import com.jurisgames.cosas.ui.warrantyDue
import com.jurisgames.cosas.ui.warrantyNote
import org.junit.Test
import java.time.LocalDate

/** The inventory's words and numbers: typed amounts, box labels, warranty reminders, printed pages. */
class HomeWordsTest {
    private fun thing(name: String, notes: String = "", lent: String = "", value: Long = 0, qty: Long = 1, cur: String = "EUR") =
        ThingItem("0123456789abcdef", name, "", "Garage › Box 3", qty, value, cur, "", "", "", notes, emptyList(), lent, "", false, 0u, 0u)

    @Test
    fun typedAmountsBecomeCents() {
        check(parseMoney("12") == 1200L) // pinned: amounts are kept in cents
        check(parseMoney("12,5") == 1250L) // pinned: a comma decimal (Spanish)
        check(parseMoney("12.50") == 1250L) // pinned: a dot decimal (English)
        check(parseMoney("1.234,56") == 123456L) // pinned: both marks, the last one is the decimal one
        check(parseMoney("1,234.56") == 123456L) // pinned: English thousands
        check(parseMoney("1.234") == 123400L) // pinned: three digits after one mark = thousands
        check(parseMoney("") == 0L) // pinned: empty = no value
        check(parseMoney("abc") == null && parseMoney("1.2.3,4,5") == null) // pinned: not an amount is refused, never guessed
        check(moneyField(1250) == "12.50" && moneyField(1200) == "12" && moneyField(0) == "") // pinned: the editor reads back what parseMoney takes
    }

    @Test
    fun aBoxLabelOpensOnlyItsOwnLink() {
        check(boxOf(BOX_LINK + "0123456789abcdef") == "0123456789abcdef") // pinned: printed labels hold this link
        check(boxOf("https://apps.jurisgames.com/cosas/join#abc") == null) // pinned: an invite isn't a box
        check(boxOf(BOX_LINK + "../../etc") == null)
        val page = labelsHtml("Casa", listOf(PlaceItem("0123456789abcdef", "Box <3>", "", "Garage › Box <3>", 1u)))
        check("<svg" in page && "Box &lt;3&gt;" in page) { page } // pinned: a QR drawing and the escaped name
    }

    @Test
    fun warrantyRemindersComeAMonthAWeekAndTheDayBefore() {
        val today = LocalDate.of(2026, 11, 29)
        check(warrantyDue("2026-12-29", today) && warrantyDue("2026-12-06", today) && warrantyDue("2026-11-29", today))
        check(!warrantyDue("2026-12-10", today) && !warrantyDue("", today)) // pinned: not every day of the month
        Lang.spanish = false
        check(warrantyNote(emptyList()) == null) // pinned: nothing due, no notification
        check(warrantyNote(listOf("Drill" to "2026-12-06"))!!.startsWith("A warranty ends soon: Drill"))
    }

    @Test
    fun aPrintedListNeverHasNotesOrWhoBorrowedIt() {
        Lang.spanish = false
        val page = listHtml("Casa", listOf(thing("Drill", notes = "the key is under the mat", lent = "Ana", value = 1000, qty = 2)), "EUR")
        check("Drill" in page && "Garage › Box 3" in page)
        check("under the mat" !in page && "Ana" !in page) { page } // pinned: never notes or the lender
        check("Total" in page)
        check(thingLine(thing("Drill", lent = "Ana", qty = 2)) == "Lent to Ana · Garage › Box 3 · ×2") // pinned: who has it first (U-C18), where, how many
        check(thingLine(thing("Drill"), within = "Garage") == "Box 3") // pinned: inside Garage only what is below it
        // U-C1: an editor opened before Sam moved the drill and wrote a note saves only what Ana changed (the serial)
        val start = ThingDraft("Drill", "garage", 1, 0, "EUR", "", "", "", "", emptyList())
        val sam = start.copy(place = "shed", notes = "the left foot is loose")
        val ana = start.copy(serial = "GSR-1")
        check(mergeEdit(start, ana, sam) == sam.copy(serial = "GSR-1")) // pinned: both changes kept
        check(mergeEdit(start, ana.copy(place = "attic"), sam).place == "attic") // pinned: what Ana changed herself wins
        check(times(100_000_000_000_00, 1_000_000) == Long.MAX_VALUE) // pinned: never wraps negative
        check(thingLine(thing("Drill"), within = "Garage › Box 3") == "Garage › Box 3") // pinned: a thing right here keeps its path (the list hides it: showPlace)
    }
}
