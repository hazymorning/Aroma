package app.aroma.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeadingQuantityParserTest {
    @Test
    fun `an amount at the start is read in every spelling, a range with both ends`() =
        listOf(
            "2 Stangen Lauch (groß)" to LeadingQuantity(2.0, null, "Stangen Lauch (groß)"),
            "200g Mehl" to LeadingQuantity(200.0, null, "g Mehl"),
            "1,5 kg Kartoffeln" to LeadingQuantity(1.5, null, "kg Kartoffeln"),
            "1.5 cups milk" to LeadingQuantity(1.5, null, "cups milk"),
            "1,05 kg Kartoffeln" to LeadingQuantity(1.05, null, "kg Kartoffeln"),
            "0.05 l Rum" to LeadingQuantity(0.05, null, "l Rum"),
            "0.33333334326744 cup sugar" to LeadingQuantity(0.33333334326744, null, "cup sugar"),
            "1.000 g Mehl" to LeadingQuantity(1000.0, null, "g Mehl"),
            "1.000-1.500 g Mehl" to LeadingQuantity(1000.0, 1500.0, "g Mehl"),
            "1,250 kg Mehl" to LeadingQuantity(1.25, null, "kg Mehl"),
            "1/2 TL Salz" to LeadingQuantity(0.5, null, "TL Salz"),
            "1⁄2 cup sugar" to LeadingQuantity(0.5, null, "cup sugar"),
            "½ Zitrone" to LeadingQuantity(0.5, null, "Zitrone"),
            "1 1/2 Tassen Mehl" to LeadingQuantity(1.5, null, "Tassen Mehl"),
            "1½ Tassen Mehl" to LeadingQuantity(1.5, null, "Tassen Mehl"),
            "1 ½ Tassen Mehl" to LeadingQuantity(1.5, null, "Tassen Mehl"),
            "1-1/2 cups flour" to LeadingQuantity(1.5, null, "cups flour"),
            "1/2-1 cup milk" to LeadingQuantity(0.5, 1.0, "cup milk"),
            "0-1/2 tsp chili" to LeadingQuantity(0.0, 0.5, "tsp chili"),
            "3-4 Kartoffeln" to LeadingQuantity(3.0, 4.0, "Kartoffeln"),
            "2 – 3 EL Öl" to LeadingQuantity(2.0, 3.0, "EL Öl"),
            "2 bis 3 EL Öl" to LeadingQuantity(2.0, 3.0, "EL Öl"),
            "2 to 3 tbsp oil" to LeadingQuantity(2.0, 3.0, "tbsp oil"),
            "1 and 1/2 cups flour" to LeadingQuantity(1.5, null, "cups flour"),
            "1 oder 2 Knoblauchzehen" to LeadingQuantity(1.0, 2.0, "Knoblauchzehen"),
            "2 Orangen" to LeadingQuantity(2.0, null, "Orangen"),
            // "bis" and "to" form a range only between two numbers.
            "4 Tomaten" to LeadingQuantity(4.0, null, "Tomaten"),
            "1 Biskuitboden" to LeadingQuantity(1.0, null, "Biskuitboden"),
            // A following number is not a fraction of the first.
            "1 12-oz can tomatoes" to LeadingQuantity(1.0, null, "12-oz can tomatoes"),
            "2 400/240 g Dosen Mais" to LeadingQuantity(2.0, null, "400/240 g Dosen Mais"),
        ).forEach { (text, quantity) -> assertEquals(text, quantity, LeadingQuantityParser.parse(text)) }

    @Test
    fun `text without an amount to scale is left alone`() =
        listOf(
            "Salz und Pfeffer",
            "Saft von 1 Zitrone",
            "Olivenöl (zum Ausbacken)",
            "4",
            "1. Schritt",
            "6er-Pack Eier",
            "1 or 2-inch piece of ginger",
            "𝟮𝟬𝟬 𝗴 Mehl",
        ).forEach { assertNull(it, LeadingQuantityParser.parse(it)) }
}
