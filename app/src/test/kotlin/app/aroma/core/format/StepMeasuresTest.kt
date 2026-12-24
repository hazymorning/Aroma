package app.aroma.core.format

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class StepMeasuresTest {
    private fun metric(text: String) = StepMeasures.convert(text, MeasureSystem.Metric, Locale.US)

    private fun us(text: String) = StepMeasures.convert(text, MeasureSystem.US, Locale.GERMANY)

    @Test
    fun `oven temperatures round to 5 °C`() =
        listOf(
            "Preheat the oven to 350°F." to "Preheat the oven to 175 °C.",
            "Bake at 375 °F for 20 minutes." to "Bake at 190 °C for 20 minutes.",
            "Roast at 425° F until golden." to "Roast at 220 °C until golden.",
            "Bake at 400F." to "Bake at 205 °C.",
            "Bake at 325 F." to "Bake at 165 °C.",
            "Heat the oven to 450 degrees F." to "Heat the oven to 230 °C.",
            "Heat the oven to 300 degrees Fahrenheit." to "Heat the oven to 150 °C.",
            "Bake at 350℉." to "Bake at 175 °C.",
            "Bake at 350º F." to "Bake at 175 °C.",
            "Heat the oil to 350–375 °F." to "Heat the oil to 175–190 °C.",
            "Heat the oil to 350 to 375°F." to "Heat the oil to 175–190 °C.",
        ).forEach { (written, converted) -> assertEquals(converted, metric(written)) }

    @Test
    fun `every side of a pan is converted`() = assertEquals("Grease a 23-by-33 cm pan.", metric("Grease a 9-by-13-inch pan."))

    @Test
    fun `oven temperatures round to 25 °F`() =
        listOf(
            "Den Backofen auf 180 °C Ober-/Unterhitze vorheizen." to "Den Backofen auf 350 °F Ober-/Unterhitze vorheizen.",
            "Bei 200 Grad 20 Minuten backen." to "Bei 400 °F 20 Minuten backen.",
            "Bei 160 Grad Umluft backen." to "Bei 325 °F Umluft backen.",
            "Bei 220 Grad Celsius backen." to "Bei 425 °F backen.",
            "Auf 170°C stellen." to "Auf 350 °F stellen.",
            "Bake at 180C/160C fan/gas 4." to "Bake at 350 °F/325 °F fan/gas 4.",
            "Bake at 200 °C (180 °C fan)." to "Bake at 400 °F (350 °F fan).",
            "Heat to 180–190 ℃." to "Heat to 350–375 °F.",
            "Auf 180°C-200°C erhitzen." to "Auf 350 °F-400 °F erhitzen.",
        ).forEach { (written, converted) -> assertEquals(converted, us(written)) }
}
