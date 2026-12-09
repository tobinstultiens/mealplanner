package dev.tobins.mealplanner.app.ingredients

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/*
 * The recognition of a photo of a nutrition table (issue 470): Tesseract 5 through Tesseract4Android, on the phone, with
 * the Dutch and English language data that ships in the app's assets. It needs no Google Play services and no network, and
 * the photo is handed over as a bitmap in memory: nothing is written to a file but the language data, once.
 */

/** Reads the text of photos with Tesseract; the language data is copied out of the assets on first use, as Tesseract reads files. */
internal class TableRecogniser(private val context: Context) {
    /**
     * The text of [photo] as a single column of text and as a single block, the two ways a table comes out best: they make
     * different mistakes, and the reading rules ([dev.tobins.mealplanner.nutrition.LabelReader]) take what they agree on. The
     * photo is scaled to [WIDTH] pixels across, as small print is read best at that size; [photo] itself is left as it was.
     */
    suspend fun recognise(photo: Bitmap): List<String> = withContext(Dispatchers.Default) {
        val data = installLanguages()
        val scaled = if (photo.width == WIDTH) photo else Bitmap.createScaledBitmap(photo, WIDTH, photo.height * WIDTH / photo.width, true)
        val engine = TessBaseAPI()
        try {
            check(engine.init(data.path, LANGUAGES, TessBaseAPI.OEM_LSTM_ONLY)) { "Tesseract could not start" }
            listOf(TessBaseAPI.PageSegMode.PSM_SINGLE_COLUMN, TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK).map { mode ->
                engine.pageSegMode = mode
                engine.setImage(scaled)
                engine.utF8Text.orEmpty()
            }
        } finally {
            engine.recycle()
            if (scaled !== photo) scaled.recycle()
        }
    }

    /**
     * The folder that holds `tessdata` with the language files. They are copied from the assets when the app was installed or
     * updated since the last copy: the app's update time is kept beside them to tell.
     */
    private fun installLanguages(): File {
        val root = File(context.noBackupFilesDir, "tesseract")
        val folder = File(root, "tessdata").apply { mkdirs() }
        val installed = File(root, "installed")
        val now = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val complete = LANGUAGES.split('+').all { File(folder, "$it.traineddata").length() > 0 }
        if (complete && installed.takeIf { it.exists() }?.readText() == now) return root
        for (language in LANGUAGES.split('+')) {
            context.assets.open("tessdata/$language.traineddata").use { from ->
                File(folder, "$language.traineddata").outputStream().use { to -> from.copyTo(to) }
            }
        }
        installed.writeText(now)
        return root
    }

    private companion object {
        const val LANGUAGES = "nld+eng"
        const val WIDTH = 2400
    }
}
