package dev.tobins.mealplanner.app

import dev.tobins.mealplanner.api.MealSlot
import dev.tobins.mealplanner.app.accounts.AccountsMsg
import dev.tobins.mealplanner.app.ingredients.IngredientsMsg
import dev.tobins.mealplanner.app.recipes.RecipesMsg
import dev.tobins.mealplanner.app.shopping.ShoppingMsg
import dev.tobins.mealplanner.app.shopping.ShoppingPlural
import dev.tobins.mealplanner.app.tracking.TrackingMsg
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.CommonPlural
import dev.tobins.mealplanner.app.ui.formatEuro
import dev.tobins.mealplanner.app.recipes.PIECE
import dev.tobins.mealplanner.app.tracking.foodAmount
import dev.tobins.mealplanner.app.ui.whenLabel
import dev.tobins.mealplanner.shopping.ShopSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StringsTest {
    private val placeholder = Regex("""\{(\d+)}""")

    private fun placeholders(text: String) = placeholder.findAll(text).map { it.groupValues[1] }.toSet()

    /** Texts that are the same in both languages on purpose: names, units, examples and words both share. */
    private val sameInBothLanguages = setOf(
        CommonMsg.DETAILS, AppMsg.SLOT_LUNCH, AccountsMsg.CARD_SERVER, AccountsMsg.CARD_ACCOUNT, AccountsMsg.CARD_APP, AppMsg.LATER,
        AppMsg.LANGUAGE_ENGLISH, AppMsg.LANGUAGE_DUTCH, CommonMsg.OFFER_WAS, TrackingMsg.WEIGHING_ROW, TrackingMsg.AVG_KCAL,
        AccountsMsg.SERVER_ADDRESS_HINT, AccountsMsg.APP_NAME, RecipesMsg.ROW_COUNTED, RecipesMsg.ROW_NOT_COUNTED, RecipesMsg.EDITOR_FOUND_COUNTS, ShoppingMsg.LINK_IS,
        TrackingMsg.NUTRIENT_OF, TrackingMsg.NUTRIENT_ONLY, TrackingMsg.ENTRY_KCAL, TrackingMsg.LOG_SCAN, TrackingMsg.LOG_TAB_RECENT,
        TrackingMsg.PICK_LOG, TrackingMsg.USUAL_COMBO, RecipesMsg.PART_BANK, RecipesMsg.PART_BANK_COUNT,
        IngredientsMsg.NEW_FOOD_PER, AccountsMsg.CARD_HEALTH_CONNECT, TrackingMsg.AMOUNT_PER_100_G, TrackingMsg.AMOUNT_PER_100_ML, TrackingMsg.AMOUNT_GRAM,
        TrackingMsg.PLACE_AT, TrackingMsg.MOVE_DAY_PICKED, RecipesMsg.TIME_UNIT, RecipesMsg.TIME_MINUTES,
        RecipesMsg.EDITOR_KCAL, RecipesMsg.EDITOR_GRAMS, RecipesMsg.EDITOR_HEADING, RecipesMsg.EDITOR_ROW_KCAL, RecipesMsg.EDITOR_SLIM_SERVINGS,
        RecipesMsg.EDITOR_QUICK_NAME, RecipesMsg.EDITOR_STEPS_AND_TIME,
        IngredientsMsg.COMPARE_PER_100_G, IngredientsMsg.COMPARE_PER_100_ML, IngredientsMsg.COMPARE_KCAL,
        IngredientsMsg.COMPARE_SCORE, IngredientsMsg.COMPARE_LINE_SCORE, IngredientsMsg.COMPARE_PRICE_PER_KG,
    )

    @Test
    fun everyMessageHasBothLanguagesAndTheSamePlaceholders() {
        for (msg in messageTables.flatten()) {
            val english = msg.text(Language.ENGLISH)
            val dutch = msg.text(Language.DUTCH)
            assertTrue(english.isNotBlank(), "$msg has no English text")
            assertTrue(dutch.isNotBlank(), "$msg has no Dutch text")
            assertEquals(placeholders(english), placeholders(dutch), "$msg uses different placeholders in Dutch")
        }
    }

    @Test
    fun theBrowserWordingClicksWhereThePhoneTaps() {
        // A text and its browser wording are in the same enum.
        val browserTexts = messageTables.flatMap { table -> table.filter { it.name.endsWith("_BROWSER") }.map { table to it } }
        assertTrue(browserTexts.isNotEmpty())
        for ((table, msg) in browserTexts) {
            assertTrue(!Regex("\\btap", RegexOption.IGNORE_CASE).containsMatchIn(msg.text(Language.ENGLISH)), "$msg says tap in a browser")
            assertTrue(!Regex("\\btik\\b", RegexOption.IGNORE_CASE).containsMatchIn(msg.text(Language.DUTCH)), "$msg says tik in a browser")
            val phone = table.first { it.name == msg.name.removeSuffix("_BROWSER") }
            assertEquals(placeholders(phone.text(Language.ENGLISH)), placeholders(msg.text(Language.ENGLISH)), "$msg and $phone differ in placeholders")
        }
    }

    @Test
    fun aTextForBothUsesTheWordingOfWhereTheAppRuns() {
        val expected = if (runsInBrowser()) "No cooking site set. Click to import recipes from one." else "No cooking site set. Tap to import recipes from one."
        assertEquals(expected, Strings.English.onWeb(RecipesMsg.SYNC_NONE, RecipesMsg.SYNC_NONE_BROWSER))
    }

    @Test
    fun aDutchTextThatEqualsTheEnglishOneIsOnPurpose() {
        // A translation that was never written would pass the test above as a copy of the English text.
        val untranslated = messageTables.flatten().filter { it.text(Language.ENGLISH) == it.text(Language.DUTCH) }
        assertEquals(emptyList(), untranslated - sameInBothLanguages, "Dutch equals English, so probably untranslated")
    }

    @Test
    fun everyPluralHasBothLanguagesAndFormsThatDiffer() {
        for (plural in pluralTables.flatten()) {
            for (language in Language.entries) {
                val one = plural.text(language, 1)
                val other = plural.text(language, 2)
                assertTrue(one.isNotBlank() && other.isNotBlank(), "$plural has an empty $language form")
                assertNotEquals(one, other, "$plural has the same text for 1 and 2 in $language")
                assertEquals(placeholders(one), placeholders(other), "$plural uses other placeholders for 1 and 2 in $language")
            }
            assertEquals(
                placeholders(plural.text(Language.ENGLISH, 1)), placeholders(plural.text(Language.DUTCH, 1)),
                "$plural uses different placeholders in Dutch",
            )
        }
    }

    @Test
    fun pluralFormsFollowTheCountForZeroOneAndTwo() {
        for ((strings, expected) in listOf(
            Strings.English to listOf("0 servings", "1 serving", "2 servings"),
            Strings.Dutch to listOf("0 porties", "1 portie", "2 porties"),
        )) {
            assertEquals(expected, listOf(0, 1, 2).map { strings.plural(CommonPlural.SERVINGS, it) })
        }
        assertEquals("What your 4 dinner picks need, per store, and what is worth stocking up on.", Strings.English.plural(ShoppingPlural.INTRO, 4))
        assertEquals("What your 1 dinner pick needs, per store, and what is worth stocking up on.", Strings.English.plural(ShoppingPlural.INTRO, 1))
    }

    @Test
    fun placeholdersAreFilledInOrderAndUnknownOnesStay() {
        assertEquals("3 of 5 kcal", fill("{0} of {1} kcal", arrayOf(3, 5)))
        assertEquals("a {1} b", fill("{0} {1} b", arrayOf("a")))
        assertEquals("{x} 1", fill("{x} {0}", arrayOf(1)))
        assertEquals("no placeholders", fill("no placeholders", arrayOf(1)))
    }

    @Test
    fun theLanguageSettingDecidesTheTextsAndTheFormats() {
        // "System" follows the device: Dutch for any nl locale, English for the rest.
        for (tag in listOf("nl-NL", "nl-BE", "nl", "nl_NL")) {
            assertEquals(Language.DUTCH, Strings.of(AppLanguage.SYSTEM, tag).language, tag)
        }
        for (tag in listOf("en-GB", "de-DE", "fr-FR", "", "en-US")) {
            assertEquals(Language.ENGLISH, Strings.of(AppLanguage.SYSTEM, tag).language, tag)
        }
        // With the system language the device's own formats stay: German numbers, English words.
        val german = Strings.of(AppLanguage.SYSTEM, "de-DE")
        assertEquals(',', german.locale.decimalSeparator)
        assertEquals("Today", german(AppMsg.TAB_TODAY))
        // An explicit choice wins over the device, texts and formats alike.
        val dutchOnBritishPhone = Strings.of(AppLanguage.DUTCH, "en-GB")
        assertEquals("Vandaag", dutchOnBritishPhone(AppMsg.TAB_TODAY))
        assertEquals("€2,50", formatEuro(2.5, dutchOnBritishPhone.locale))
        val englishOnDutchPhone = Strings.of(AppLanguage.ENGLISH, "nl-NL")
        assertEquals("Today", englishOnDutchPhone(AppMsg.TAB_TODAY))
        assertEquals("€2.50", formatEuro(2.5, englishOnDutchPhone.locale))
    }

    @Test
    fun everyShopSectionHasADutchTitle() {
        for (section in ShopSection.entries) {
            val dutch = Strings.Dutch.sectionTitle(section.title)
            assertNotEquals(section.title, dutch, "${section.name} is not translated")
            assertEquals(section.title, Strings.English.sectionTitle(section.title))
        }
        assertEquals("Groente en fruit", Strings.Dutch.sectionTitle("Fruit and vegetables"))
    }

    @Test
    fun aSectionTheAppDoesNotKnowIsShownAsItCame() {
        assertEquals("Pet food", Strings.Dutch.sectionTitle("Pet food"))
    }

    @Test
    fun slotsAreNamedInBothLanguages() {
        assertEquals(listOf("breakfast", "lunch", "dinner", "snack"), MealSlot.entries.map { Strings.English.slot(it) })
        assertEquals(listOf("ontbijt", "lunch", "avondeten", "tussendoortje"), MealSlot.entries.map { Strings.Dutch.slot(it) })
        assertEquals("Avondeten", Strings.Dutch.slot(MealSlot.DINNER, capitalised = true))
    }

    @Test
    fun profileProblemsAreWordedInTheAppsLanguage() {
        assertEquals("Weight must be between 30 and 300", Strings.English.profileProblem("weightKg must be between 30 and 300"))
        assertEquals("Leeftijd moet tussen 18 en 100 liggen", Strings.Dutch.profileProblem("ageYears must be between 18 and 100"))
        assertEquals("something else", Strings.Dutch.profileProblem("something else"))
    }

    @Test
    fun theLanguageChoiceIsStoredLikeTheTheme() {
        val storage = MemorySettingsStorage()
        assertEquals(AppLanguage.SYSTEM, storage.appLanguage())
        storage.saveAppLanguage(AppLanguage.DUTCH)
        assertEquals(AppLanguage.DUTCH, storage.appLanguage())
        storage.set("language", "KLINGON")
        assertEquals(AppLanguage.SYSTEM, storage.appLanguage())
    }

    @Test
    fun datesAndFactsFollowTheChosenLanguage() {
        assertEquals("vandaag 12:40", whenLabel("2026-11-15", "12:40", "2026-11-15", Strings.Dutch))
        assertEquals("gisteren 12:40", whenLabel("2026-11-14", "12:40", "2026-11-15", Strings.Dutch))
        assertEquals("vr 13 nov 12:40", whenLabel("2026-11-13", "12:40", "2026-11-15", Strings.Dutch))
        assertEquals("2 stuks", foodAmount(2.0, PIECE, Strings.Dutch))
        assertEquals("1,5 stuks", foodAmount(1.5, PIECE, Strings.Dutch))
        assertEquals("1 stuk", foodAmount(1.0, PIECE, Strings.Dutch))
        assertEquals("1 piece", foodAmount(1.0, PIECE, Strings.English))
    }
}
