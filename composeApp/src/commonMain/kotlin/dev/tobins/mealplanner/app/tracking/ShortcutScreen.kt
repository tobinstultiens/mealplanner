package dev.tobins.mealplanner.app.tracking

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ingredients.rememberBarcodeScanner
import dev.tobins.mealplanner.app.rememberToday
import kotlinx.serialization.json.Json

/**
 * The two screens a shortcut on the app's icon opens (issue 526), each for today: the scanner, or Log food. They are the
 * diary's own, drawn by [ShortcutScreen] where the diary would be.
 */
enum class Shortcut {
    SCAN,
    LOG_FOOD;

    companion object {
        /** Keeps the open one in the saved instance state by its name. */
        val Saver: Saver<Shortcut?, String> = Saver(save = { it?.name.orEmpty() }, restore = { name -> entries.firstOrNull { it.name == name } })
    }
}

/**
 * The scanner or Log food for today, opened from outside the diary; [onClose] leaves it, to the diary. It works as the
 * diary's buttons do ([DiaryScreen]): the scanner closed with foods waiting, or for a barcode the account has no food of,
 * goes on to Log food with them picked; what the scanner logs ends it and is handed to the diary, which shows its bar with "Undo" ([onClose] gets it).
 */
@Composable
internal fun ShortcutScreen(api: ApiClient, shortcut: Shortcut, onClose: (ScannerState.Logged?) -> Unit) = ShortcutScreen(api, shortcut, onClose, rememberBarcodeScanner())

/** [ShortcutScreen] with the [scanner] given, which a test gives as a fake camera. */
@Composable
internal fun ShortcutScreen(api: ApiClient, shortcut: Shortcut, onClose: (ScannerState.Logged?) -> Unit, scanner: BarcodeScanner?) {
    // Today as the screen was opened: the day is kept, so that a scan started before midnight stays on its day.
    val today = rememberToday()
    val date = rememberSaveable { today }
    var logging by rememberSaveable { mutableStateOf(shortcut == Shortcut.LOG_FOOD) }
    var logStart by rememberSaveable { mutableStateOf<String?>(null) }
    fun logFrom(start: LogFoodState.Place) {
        logStart = Json.encodeToString(LogFoodState.Place.serializer(), start)
        logging = true
    }
    if (logging) {
        BackHandler(enabled = true) { onClose(null) }
        val start = logStart?.let { Json.decodeFromString(LogFoodState.Place.serializer(), it) }
        LogFoodScreen(api, date, onBack = { onClose(null) }, onDone = { onClose(null) }, scanner, start)
        return
    }
    OpenScanner(
        api, { ScannerState.start(date, timeNow()) }, scanner,
        onClose = { if (it.picks.isEmpty()) onClose(null) else logFrom(LogFoodState.Place(it.date, it.time, picks = it.picks)) },
        onNew = { it, barcode ->
            logFrom(LogFoodState.Place(it.date, it.time, picks = it.picks, newFood = FoodSource.BARCODE, scanned = ScanResult.Read(barcode)))
        },
        onLogged = onClose,
    )
}
