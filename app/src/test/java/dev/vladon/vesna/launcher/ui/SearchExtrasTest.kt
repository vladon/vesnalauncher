package dev.vladon.vesna.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchExtrasTest {
    private fun assertExact(expected: String, query: String) {
        assertEquals(query, expected, calculateSearch(query)?.exact)
    }

    @Test
    fun parcelNumbersRequireTheWholeAsciiIdentifierAndItsCheckDigit() {
        val sample = "1Z999AA10123456784"
        assertEquals(true, isUpsParcelNumber(sample))
        for (invalid in listOf(sample.lowercase(), sample.dropLast(1), sample + "0", " $sample", "1Z999AA10123456780", "1Z999АA10123456784", "1Z999AA1012345678A", "1Z999AA1012345678/", "9400111899223856928499")) {
            assertEquals(invalid, false, isUpsParcelNumber(invalid))
        }
    }

    @Test
    fun arithmeticHonorsPrecedenceParenthesesAndNegatives() {
        assertExact("7", "1 + 2 * 3")
        assertExact("-9", "-(1 + 2) * 3")
        assertExact("0.5", "1 / 2")
        assertExact("0", "1-1")
        assertExact("-5", "-5")
        assertEquals(
            SearchCalculation("0.3333333333333333", "0.3333333333333333", null, null, null),
            calculateSearch("1/3"),
        )
    }

    @Test
    fun explicitConversionsUseTheRequestedUnit() {
        assertExact("6.21371192237334 mi", "10km to mi")
        assertExact("1.609344 km", "1 mile in km")
        assertExact("2.54 cm", "1 in to cm")
        assertExact("0.45359237 kg", "1 lb to kg")
        assertExact("2 lb", "0.90718474 kg in lbs")
        assertExact("16 oz", "1 pound to ounces")
        assertExact("28.349523125 g", "1 унция в г")
        assertExact("2 oz", "56,69904625 г в унции")
        assertExact("0.5 lb", "8 унций в фунты")
        assertExact("1500 mL", "1.5 L to ml")
        assertExact("0.5 L", "500 Milliliters to liters")
        assertExact("0.25 L", "250 мл в л")
        assertExact("2.414016 km", " 1,5 мили в км ")
        assertExact("0 °C", "32°F to C")
        assertExact("-40 °F", "-40 celsius in °F")
        assertExact("212 °F", "100 °С в °Ф")
    }

    @Test
    fun conversionQuantitiesSupportFractionsAndArithmetic() {
        assertExact("226.796185 g", "1/2 pounds in grams")
        assertExact("-226.796185 g", "-1/2 lb to g")
        assertExact("1500 m", "(1 + 2) / 2 km to m")
        assertExact("3000 mL", "(1,5*2) liters in ml")
        assertExact("1.864113576712002 mi", "1+2 km to mi")
        assertExact("-17.5 °C", "1/2 F")
        assertExact("33.80000000000000018 °F", "1.0000000000000001 c to f")
    }

    @Test
    fun temperaturesDefaultToTheOppositeScale() {
        assertExact("21.11111111111111 °C", "70F")
        assertExact("21.11111111111111 °C", "70°F")
        assertExact("158 °F", "70C")
        assertExact("158 °F", "70°C")
        assertExact("-40 °C", "-40 fahrenheit")
        assertExact("-40 °F", "-40 цельсия")
        assertExact("212 °F", "100°С")
        assertExact("0 °C", "32 °Ф")
    }

    @Test
    fun omittedTargetsUseTheSourceUnitsDefault() {
        for ((query, expected) in listOf(
            "1mm" to "0.0394 in",
            "1 cm" to "0.394 in",
            "1 metre" to "3.281 ft",
            "1/2 km" to "0.311 mi",
            "0.01 km" to "0.00621 mi",
            "1 in" to "2.54 cm",
            "1 ft" to "0.305 m",
            "1 yard" to "36 in",
            "1 миля" to "1.609 km",
            "1 gram" to "0.0353 oz",
            "1 oz" to "28.35 g",
            "1 ounce" to "28.35 g",
            "1 кг" to "2.205 lb",
            "1/2 pounds" to "0.227 kg",
            "70F" to "21 °C",
        )) {
            val calculation = requireNotNull(calculateSearch(query)) { query }
            assertEquals(query, expected, "${calculation.result} ${calculation.unit?.symbol}")
        }
    }

    @Test
    fun sourceAndResultAreRoundedIndependentlyAfterConversion() {
        assertEquals(
            SearchCalculation("97.88 °F", "98", SearchUnit.FAHRENHEIT, "37", SearchUnit.CELSIUS),
            calculateSearch("36.6C"),
        )
        assertEquals(
            SearchCalculation("226.796185 g", "226.8", SearchUnit.GRAM, "0.5", SearchUnit.POUND),
            calculateSearch("1/2 pounds in grams"),
        )
        assertEquals(
            SearchCalculation("6.21371192237334 mi", "6.214", SearchUnit.MILE, "10", SearchUnit.KILOMETRE),
            calculateSearch("10km"),
        )
    }

    @Test
    fun roundingUsesAbsoluteMagnitudeAndPlainDecimals() {
        for ((query, source, result) in listOf(
            Triple("-10.125 kg to g", "-10.13", "-10125"),
            Triple("-9.8765 g to kg", "-9.877", "-0.00988"),
            Triple("0.12345 g to kg", "0.123", "0.000123"),
            Triple("0.000000001 g to kg", "0.000000001", "0.000000000001"),
            Triple("0.00 mm", "0", "0"),
        )) {
            val calculation = requireNotNull(calculateSearch(query)) { query }
            assertEquals(query, source, calculation.source)
            assertEquals(query, result, calculation.result)
        }
    }

    @Test
    fun invalidOrAmbiguousConversionExpressionsHaveNoResult() {
        for (query in listOf(
            "1/2 L", "1/2 ml", "70K", "70°", "70F to", "70F today", "70F to f",
            "1/0 pounds in grams", "1 / (2 - 2) lb to g", "1/2 C to kg",
            " ".repeat(240) + "?F",
            "(1+2 km to m", "2 kg + 1 kg to g", "1,2,3 kg to g",
            "(".repeat(33) + "1" + ")".repeat(33) + " km to m",
            "9".repeat(200) + "*" + "9".repeat(100) + " kg to g",
        )) {
            assertNull(query, calculateSearch(query))
        }
    }

    @Test
    fun conversionLengthLimitIncludesTheWholeQuery() {
        val atLimit = "1km to m" + " ".repeat(248)
        assertEquals(256, atLimit.length)
        assertExact("1000 m", atLimit)
        assertNull(calculateSearch("$atLimit "))
    }

    @Test
    fun explicitTargetsMustBeKnownDistinctAndCompatible() {
        for (query in listOf(
            "1 Mm", "1 km to unknown", "1 oz to ml", "70F to K",
            "10 km mi", "10 to mi", "10 in cm", "1 km to", "1 kg to km",
            "1 C to L", "1 gallon to L", "2 m to meters", "1..5 L to mL",
            "1 Mm to m", "1 L to ML",
            "1 km to mi today", "1e300 km to m", "9".repeat(250) + " km to m",
        )) {
            assertNull(query, calculateSearch(query))
        }
    }

    @Test
    fun invalidExpressionsAndOverflowHaveNoResult() {
        for (expression in listOf(
            "1/0", "1+", "2(3)", "1..2+3", "1+2 trailing", "7",
            "9".repeat(200) + "*" + "9".repeat(100), "(".repeat(40) + "1+1" + ")".repeat(40),
        )) {
            assertNull(expression, calculateSearch(expression))
        }
    }
}
