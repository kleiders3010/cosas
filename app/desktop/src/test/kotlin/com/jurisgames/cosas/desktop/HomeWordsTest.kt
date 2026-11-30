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
import com.jurisgames.cosas.ui.lentFor
import com.jurisgames.cosas.ui.placeIndent
import com.jurisgames.cosas.ui.placeMatches
import com.jurisgames.cosas.ui.placeWhere
import com.jurisgames.cosas.ui.lentOldestFirst
import com.jurisgames.cosas.ui.mergeEdit
import com.jurisgames.cosas.ui.times
import com.jurisgames.cosas.core.ThingDraft
import com.jurisgames.cosas.ui.warrantyDue
import com.jurisgames.cosas.ui.warrantyMark
import com.jurisgames.cosas.ui.warrantyNote
import org.junit.Test
import java.time.LocalDate

/** The inventory's words and numbers: typed amounts, box labels, warranty reminders, printed pages. */
class HomeWordsTest {
    private fun thing(name: String, notes: String = "", lent: String = "", value: Long = 0, qty: Long = 1, cur: String = "EUR", lentOn: String = "") =
        ThingItem("0123456789abcdef", name, "", "Garage › Box 3", qty, value, cur, "", "", "", notes, emptyList(), lent, lentOn, false, 0u, 0u)

    @Test
    fun manyPlacesCanBeSearchedAndDeepOnesKeepRoom() {
        // U-C23
        val ps = listOf(PlaceItem("a", "Garage", "", "Garage", 0u), PlaceItem("b", "Caja de invierno", "a", "Garage › Caja de invierno", 1u),
            PlaceItem("c", "Box 9", "b", "Garage › Caja de invierno › S1 › S2 › S3 › Box 9", 5u))
        check(placeMatches(ps, "").size == 3 && placeMatches(ps, "INVIERNO").map { it.id } == listOf("b", "c")) // pinned: name or path, case ignored
        check(placeMatches(ps, "garage box").map { it.id } == listOf("c")) // pinned: every word must match
        check(placeIndent(5) == placeIndent(4) && placeIndent(1) < placeIndent(2)) // pinned: the indent stops at 4 levels
        check(placeWhere(ps[2], searching = false) == "Garage › Caja de invierno › S1 › S2 › S3" && placeWhere(ps[1], searching = false) == null) // pinned: path shown only when the indent can't say it
        check(placeWhere(ps[1], searching = true) == "Garage") // pinned: a search hit says where it is
    }

    @Test
    fun aLentThingSaysSinceWhenAndTheOldestComesFirst() {
        Lang.spanish = false
        val today = LocalDate.of(2026, 11, 30)
        check(thingLine(thing("Drill", lent = "Mike", lentOn = "2026-11-09"), on = today).startsWith("Lent to Mike · 3 weeks")) // pinned: U-C16
        check(lentFor("2026-11-30", today) == "since today" && lentFor("2026-11-27", today) == "3 days" && lentFor("", today) == null) // pinned: the units chosen for U-C16
        check(lentFor("2026-08-30", today) == "3 months" && lentFor("2024-01-01", today) == "2 years") // pinned: the units chosen for U-C16
        val order = lentOldestFirst(listOf(thing("A", lent = "x"), thing("B", lent = "y", lentOn = "2026-11-20"), thing("C", lent = "z", lentOn = "2026-01-05"), thing("D")))
        check(order.map { it.name } == listOf("C", "B", "A")) { order.map { it.name } } // pinned: oldest first, undated last, not lent left out
        Lang.spanish = true
        check(lentFor("2026-11-09", today) == "3 semanas") // pinned: Spanish has its own units
        Lang.spanish = false
    }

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
        check(!warrantyDue("2026-12-10", today, posted = 30) && !warrantyDue("", today)) // pinned: the month mark rings once, not every day
        // a missed morning is caught up; one added with 5 days left still gets its week reminder (U-C24)
        check(warrantyDue("2026-12-05", today, posted = 30) && warrantyDue("2026-12-04", today) && !warrantyDue("2026-12-04", today, posted = 7))
        check(warrantyMark("2026-11-29", today) == 0 && warrantyMark("2026-11-28", today) == null && warrantyMark("2027-01-05", today) == null) // pinned: last day / ended / too far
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
        // U-C17: room by room with a subtotal each, value each and of all, no place last
        val kitchen = thing("Chair", value = 5000, qty = 4).copy(path = "Kitchen")
        val loose = thing("Lamp", value = 100).copy(path = "")
        val rooms = listHtml("Casa", listOf(loose, kitchen, thing("Drill", value = 1000)), "EUR")
        check(rooms.indexOf("<h2>Garage") < rooms.indexOf("<h2>Kitchen") && rooms.indexOf("<h2>Kitchen") < rooms.indexOf("<h2>No place")) { rooms } // pinned: rooms in order, unplaced last
        check(rooms.split("Subtotal").size == 4 && "Value each" in rooms && "Value of all" in rooms) { rooms } // pinned: a subtotal per room, both value columns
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
