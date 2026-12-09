package dev.tobins.mealplanner.app.recipes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecipePicturesTest {
    @Test
    fun theServersRelativeAddressIsMadeFull() {
        assertEquals(
            "https://meals.example.nl/api/recipes/4/image?v=ab",
            recipePictureAddress("https://meals.example.nl", "/api/recipes/4/image?v=ab"),
        )
        assertEquals(
            "https://meals.example.nl/api/recipes/4/image?v=ab",
            recipePictureAddress("https://meals.example.nl/", "/api/recipes/4/image?v=ab"),
        )
    }

    @Test
    fun noPictureMeansNoAddress() {
        assertNull(recipePictureAddress("https://meals.example.nl", null))
    }

    @Test
    fun anAddressOfAnotherHostIsNeverUsed() {
        // The login token goes along with every request, so it must only ever reach our own server.
        assertNull(recipePictureAddress("https://meals.example.nl", "https://elsewhere.example/p.jpg"))
        assertNull(recipePictureAddress("https://meals.example.nl", "//elsewhere.example/p.jpg"))
    }
}
