package dev.tobins.mealplanner.api

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The list's prices are new (issue 787): one saved or answered without them still reads, and says none. */
class WeekShoppingPriceTest {
    @Test
    fun aListWithoutPricesReadsWithNone() {
        val saved = """{"weekStart":"2026-11-16","groups":[{"store":"AH","rows":[{"key":"i1","name":"Butter","category":"Dairy"}]}]}"""

        val list = Json.decodeFromString<WeekShopping>(saved)

        val group = list.groups.single()
        val row = group.rows.single()
        assertNull(list.price)
        assertNull(group.price)
        assertEquals(listOf(0, 0), listOf(list.unpriced, group.unpriced))
        assertEquals(Triple(null, false, null), Triple(row.price, row.priceAbout, row.priceStore))
    }
}
