package dev.tobins.mealplanner.app.recipes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.tobins.mealplanner.app.ingredients.PhotoScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * A recipe's photo on the phone (issue 538): the camera of the nutrition table's photo, without its frame, or the system's
 * photo picker, which needs no permission. Either picture is made upright and smaller here and sent as a JPEG; nothing is
 * saved on the phone.
 */

/** The picker; "Take a photo" only on a phone with a camera (the app installs on one without: its manifest does not require one). */
@Composable
actual fun rememberRecipePhotoPicker(onPicked: (ByteArray) -> Unit, onProblem: (PhotoProblem) -> Unit): RecipePhotoPicker? {
    val context = LocalContext.current
    val picked by rememberUpdatedState(onPicked)
    val problem by rememberUpdatedState(onProblem)
    val scope = rememberCoroutineScope()
    // Saved, so that the camera open when the phone is turned stays open.
    var cameraOpen by rememberSaveable { mutableStateOf(false) }

    /** Makes [read]'s picture a small JPEG away from the main thread, and hands it on; one that cannot be read is said. */
    fun send(read: () -> Bitmap?) {
        scope.launch {
            val jpeg = withContext(Dispatchers.Default) {
                try {
                    read()?.let(::smallJpeg)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            if (jpeg != null) picked(jpeg) else problem(PhotoProblem.UNREADABLE)
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { send { decode(context, it) } }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cameraOpen = true else problem(PhotoProblem.CAMERA_REFUSED)
    }
    if (cameraOpen) {
        PhotoScreen(
            help = null,
            onTaken = { photo ->
                cameraOpen = false
                send { photo }
            },
            onUnavailable = {
                cameraOpen = false
                problem(PhotoProblem.CAMERA_UNAVAILABLE)
            },
            onClose = { cameraOpen = false },
        )
    }
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    return object : RecipePhotoPicker {
        override val canPhotograph = hasCamera

        override fun photograph() {
            // Read now: the camera may have been allowed in the settings since the last tap.
            val allowed = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (allowed) cameraOpen = true else permission.launch(Manifest.permission.CAMERA)
        }

        override fun choose() = gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

/**
 * The picture at [uri], upright and read at about [PHOTO_LONGEST_SIDE] or more on its longest side; null when it is no
 * picture. From Android 9 the platform's decoder reads every kind of picture the phone has (HEIF too) and turns it as its
 * EXIF data says; before, the EXIF orientation is applied here.
 */
private fun decode(context: Context, uri: Uri): Bitmap? {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height))
            // Software pixels, which Bitmap.compress and scaling read.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    // The platform's reader on Android 8, where the decoder above is not there; it reads only what it needs of the file.
    @Suppress("ExifInterface")
    val orientation = resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    return bitmap.upright(orientation ?: ExifInterface.ORIENTATION_NORMAL)
}

/** The largest power of two to read a [width] × [height] picture by that still leaves its longest side [PHOTO_LONGEST_SIDE] or more. */
private fun sampleSize(width: Int, height: Int): Int {
    var sample = 1
    while (max(width, height) / (sample * 2) >= PHOTO_LONGEST_SIDE) sample *= 2
    return sample
}

/** [this] turned or mirrored as the EXIF [orientation] says it is meant to be seen. */
private fun Bitmap.upright(orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> matrix.apply { setRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> matrix.apply { setRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return this
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true).also { if (it !== this) recycle() }
}

/** [photo] at most [PHOTO_LONGEST_SIDE] on its longest side, as a JPEG; the bitmaps are let go of. */
private fun smallJpeg(photo: Bitmap): ByteArray {
    val factor = PHOTO_LONGEST_SIDE.toFloat() / max(photo.width, photo.height)
    val small = if (factor >= 1f) photo else Bitmap.createScaledBitmap(photo, (photo.width * factor).roundToInt(), (photo.height * factor).roundToInt(), true)
    val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
    if (small !== photo) small.recycle()
    photo.recycle()
    return bytes
}

/** Good enough for the server to make its own copy from, and a few hundred KB. */
private const val JPEG_QUALITY = 85
