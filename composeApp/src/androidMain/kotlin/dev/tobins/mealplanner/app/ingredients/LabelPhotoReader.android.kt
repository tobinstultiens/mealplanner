package dev.tobins.mealplanner.app.ingredients

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.nutrition.LabelReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/*
 * The camera side of the photo of a nutrition table (issue 470): CameraX shows the preview and takes one picture in memory,
 * which [TableRecogniser] reads. The picture is never saved to the gallery or to a file, and nothing is sent anywhere.
 */

/** A reader on a phone that has a camera; null on one without (the app installs there too: its manifest does not require one). */
@Composable
actual fun rememberLabelPhotoReader(): LabelPhotoReader? {
    val context = LocalContext.current
    val t = LocalStrings.current
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return null
    // Saved, so that the camera open when the phone is turned stays open: it is bound again, and a permission once given is not asked again.
    var open by rememberSaveable { mutableStateOf(false) }
    val reader = remember(context) { CameraLabelReader(context) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    // Read again on every resume: the camera may have been allowed in the system settings meanwhile.
    DisposableEffect(lifecycle, reader) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reader.readPermission() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) open = true else reader.onResult?.invoke(PhotoResult.Refused)
    }
    SideEffect {
        reader.start = {
            // Read now, not remembered: the person may have allowed it in the settings since the last tap.
            reader.readPermission()
            if (reader.cameraAllowed) open = true
            else permission.launch(Manifest.permission.CAMERA)
        }
    }
    if (open) {
        PhotoScreen(
            help = t(IngredientsMsg.PHOTO_HELP),
            onTaken = { photo ->
                open = false
                reader.onResult?.invoke(PhotoResult.Reading)
                scope.launch {
                    val result = try {
                        PhotoResult.Read(LabelReader.read(TableRecogniser(context).recognise(photo)))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        PhotoResult.Failed
                    } finally {
                        photo.recycle()
                    }
                    reader.onResult?.invoke(result)
                }
            },
            onUnavailable = {
                open = false
                reader.onResult?.invoke(PhotoResult.Unavailable)
            },
            onClose = { open = false },
        )
    }
    return reader
}

/** The reader a screen holds: [start] is set by [rememberLabelPhotoReader], which owns the state of the camera. */
private class CameraLabelReader(private val context: Context) : LabelPhotoReader {
    override var onResult: ((PhotoResult) -> Unit)? = null
    override var cameraAllowed by mutableStateOf(allowed())
        private set
    var start: () -> Unit = {}

    override fun photograph() = start()

    private fun allowed() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun readPermission() {
        cameraAllowed = allowed()
    }

    override fun openSettings() {
        val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The camera: its preview over the whole screen, a way back, the torch where the phone has one, and the button that takes
 * the photo; with [help], a frame to hold the subject in and that line of help over it (a nutrition table's), without, the
 * preview alone (a recipe's photo, issue 538). [onTaken] gets the one picture, upright and in memory; [onUnavailable] when
 * the camera cannot be opened or the picture not taken; [onClose] for the way back.
 */
@Composable
internal fun PhotoScreen(help: String?, onTaken: (Bitmap) -> Unit, onUnavailable: () -> Unit, onClose: () -> Unit) {
    val t = LocalStrings.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val taken = rememberUpdatedState(onTaken)
    val unavailable = rememberUpdatedState(onUnavailable)
    val preview = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var shooting by remember { mutableStateOf(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }

    DisposableEffect(lifecycle) {
        val main = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        val picture = Preview.Builder().build().apply { setSurfaceProvider(preview.surfaceProvider) }
        val ready = ProcessCameraProvider.getInstance(context)
        ready.addListener({
            try {
                provider = ready.get().also { camera = it.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, picture, capture) }
            } catch (_: Exception) {
                if (done.compareAndSet(false, true)) unavailable.value()
            }
        }, main)
        onDispose {
            done.set(true)
            provider?.unbind(picture, capture)
            camera = null
        }
    }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    DisposableEffect(camera, torch) {
        camera?.cameraControl?.enableTorch(torch)
        onDispose {}
    }

    fun shoot() {
        // Before the camera is bound there is nothing to take; the button is shown meanwhile, so the screen is never bare.
        if (shooting || camera == null) return
        shooting = true
        capture.targetRotation = preview.display?.rotation ?: capture.targetRotation
        capture.takePicture(
            executor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    // Decoded in memory and handed on; the camera's own picture is closed at once.
                    val photo = try {
                        image.use { it.toBitmap().turned(it.imageInfo.rotationDegrees) }
                    } catch (_: Exception) {
                        null
                    }
                    ContextCompat.getMainExecutor(context).execute {
                        if (done.compareAndSet(false, true)) {
                            if (photo != null) taken.value(photo) else unavailable.value()
                        } else {
                            photo?.recycle()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    ContextCompat.getMainExecutor(context).execute { if (done.compareAndSet(false, true)) unavailable.value() }
                }
            },
        )
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView({ preview }, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                // A frame to hold the table in, over the preview; the whole picture is read, so a table that reaches past it is read too.
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp)) {
                    // A dark ring around a white one, as the barcode scanner's: the frame shows on a white pack as well as on a black one.
                    if (help != null) {
                        Box(
                            Modifier.fillMaxSize()
                                .border(7.dp, Color.Black.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                .padding(2.dp).border(3.dp, Color.White, RoundedCornerShape(12.dp)),
                        )
                    }
                }
                help?.let {
                    Text(
                        it,
                        Modifier.padding(horizontal = 32.dp, vertical = 8.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).padding(12.dp),
                        color = Color.White,
                    )
                }
                // On a dark disc and enabled from the first frame on, so that it is seen on any picture and before the camera has one.
                Box(Modifier.padding(bottom = 16.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(16.dp)).padding(8.dp)) {
                    PrimaryButton(::shoot, enabled = !shooting) { Text(t(IngredientsMsg.PHOTO_SHOOT)) }
                }
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ScanControl(t(IngredientsMsg.PHOTO_CLOSE), AppIcons.Close, lit = false, onClick = onClose)
                Box(Modifier.weight(1f))
                if (camera?.cameraInfo?.hasFlashUnit() == true) {
                    val state = t(if (torch) IngredientsMsg.SCAN_TORCH_ON else IngredientsMsg.SCAN_TORCH_OFF)
                    ScanControl(
                        t(IngredientsMsg.SCAN_TORCH), if (torch) AppIcons.Torch else AppIcons.TorchOff, lit = torch,
                        onClick = { torch = !torch },
                        modifier = Modifier.semantics { stateDescription = state },
                    )
                }
            }
        }
    }
}

/** [this] turned by [degrees], so that it stands upright as the camera was held. */
private fun Bitmap.turned(degrees: Int): Bitmap {
    if (degrees == 0) return this
    val turned = Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
    recycle()
    return turned
}
