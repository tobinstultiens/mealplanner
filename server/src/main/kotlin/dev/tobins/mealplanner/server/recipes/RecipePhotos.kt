package dev.tobins.mealplanner.server.recipes

import dev.tobins.mealplanner.api.RecipeDetail
import dev.tobins.mealplanner.api.RecipePhotoReason
import io.ktor.http.HttpStatusCode
import java.security.MessageDigest
import java.time.Instant

/**
 * A photo that was not taken, answered with [status] and `{"error": message, "reason": reason}` ([RecipePhotoReason]), so
 * that the app says why in its own words.
 */
class PhotoRefused(val status: HttpStatusCode, val reason: String, message: String) : RuntimeException(message) {
    companion object {
        fun tooLarge() = PhotoRefused(
            HttpStatusCode.PayloadTooLarge, RecipePhotoReason.TOO_LARGE,
            "A photo may be at most ${RecipePhotoReason.MAX_UPLOAD_BYTES / (1024 * 1024)} MB",
        )
    }
}

/**
 * The account's own photos of its recipes (issue 538): one per recipe of mine, taken or chosen on the phone, shown where the
 * cooking site's picture shows and in its place. What is sent is not trusted: it is decoded and drawn anew as a reduced
 * JPEG ([WebPicture.ofUpload]), only a JPEG or a PNG, and that copy is all that is kept, in the database, with the recipe.
 * The account's photos together take at most [roomBytes], so that no account can fill the server's disk.
 *
 * A photo is a change in the app: the recipe no longer goes back to the bank, where the next sync would put the site's
 * picture in its place unseen (issue 340). It goes with its recipe, and Undo of a deletion brings it back with it
 * ([RecipeDeletions]).
 */
class RecipePhotos(
    private val store: RecipeStore,
    private val mine: MyRecipes,
    private val view: RecipeView,
    private val roomBytes: Long = RecipePhotoReason.ACCOUNT_BYTES,
    private val now: () -> Instant = Instant::now,
) {
    /** The account's own photo of recipe [id], as JPEG bytes; null when it has none, or the recipe is another account's. */
    fun find(id: Long): ByteArray? = store.photoOf(id)

    /**
     * Makes [sent] the photo of one of my recipes [id] (another account's: 404; one only in the bank: 409), in place of the
     * picture it had, and answers the recipe. Refused when it is no picture the server takes (415) or the account's photos
     * would take more than their room (409); the picture it had then stays.
     */
    fun set(id: Long, sent: ByteArray): RecipeDetail {
        // Asked before the picture is decoded, which takes a moment, and again where it is written.
        mine.requireMine(id)
        val jpeg = try {
            WebPicture.ofUpload(sent)
        } catch (e: UnusablePicture) {
            throw PhotoRefused(HttpStatusCode.UnsupportedMediaType, RecipePhotoReason.NOT_A_PICTURE, "Not a photo the server takes: ${e.message}")
        }
        store.writing {
            mine.requireMine(id)
            if (store.photoBytesBesides(id) + jpeg.size > roomBytes) {
                throw PhotoRefused(HttpStatusCode.Conflict, RecipePhotoReason.FULL, "Your photos take all the room there is: remove one first")
            }
            store.setPhoto(id, jpeg, versionOf(jpeg), now())
        }
        return view.found(id)
    }

    /**
     * Takes the picture off one of my recipes [id] (another account's: 404; one only in the bank: 409): its own photo, or the
     * cooking site's picture it was taken with. A recipe without a picture stays as it is.
     */
    fun remove(id: Long): RecipeDetail {
        store.writing {
            val row = mine.requireMine(id)
            if (row.imageVersion != null) store.removePicture(id, now())
        }
        return view.found(id)
    }

    /** 64 bits of the photo's SHA-256: the version its address carries, which changes with the photo. */
    private fun versionOf(jpeg: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(jpeg).take(8).joinToString("") { "%02x".format(it) }
}
