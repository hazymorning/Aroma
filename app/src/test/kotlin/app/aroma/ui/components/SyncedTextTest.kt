package app.aroma.ui.components

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncedTextTest {
    private val text = SyncedText("")

    private fun type(typed: String, text: SyncedText = this.text) {
        text.field.setTextAndPlaceCursorAtEnd(typed)
        text.send()
    }

    @Test
    fun `what comes back late takes nothing from what was typed since, and a new text still comes in`() {
        type("Mil")
        type("Milch")

        text.take("Mil")
        assertEquals("Milch", text.field.text.toString())

        text.take("Milch")
        text.take("")
        assertEquals("", text.field.text.toString())
    }

    @Test
    fun `a row for one line keeps the first of several and passes on all`() {
        val passedOn = mutableListOf<String>()
        val row = SyncedText("Mehl", oneLine = true)
        row.onChange = passedOn::add

        type("Mehl\r\nEier", row)

        assertEquals(listOf("Mehl\r\nEier"), passedOn)
        assertEquals("Mehl", row.field.text.toString())
    }

    @Test
    fun `Done passes on what was typed, then acts`() {
        val happened = mutableListOf<String>()
        text.onChange = happened::add
        text.field.setTextAndPlaceCursorAtEnd("Milch")

        text.onKeyboardAction { happened += "add" }!!.onKeyboardAction { happened += "default" }

        assertEquals(listOf("Milch", "add"), happened)
    }
}
