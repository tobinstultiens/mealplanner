package dev.tobins.mealplanner.app.ingredients

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalContext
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/*
 * The camera side of the barcode scan (issue 356): CameraX shows the preview and hands over frames, which BarcodeReader
 * reads. Neither the preview nor a frame is stored or sent; only the digits go on.
 */

/** The aiming frame's size in dp, [width] by [height]. */
internal data class FrameSize(val width: Float, val height: Float)

/**
 * The aiming frame for the space of [availableWidth] by [availableHeight] dp that is left above the help line: wider than
 * tall as a barcode is, sized from the smaller side so that it fits held upright or sideways, and never taller than the
 * space less a margin above and below, whatever the help line's height (a large font makes it tall).
 */
internal fun scanFrameSize(availableWidth: Float, availableHeight: Float): FrameSize {
    val margin = 16f
    val wanted = minOf(availableWidth, availableHeight) * 0.8f
    val width = maxOf(0f, minOf(wanted, (availableHeight - 2 * margin) * FRAME_ASPECT))
    return FrameSize(width, width / FRAME_ASPECT)
}

private const val FRAME_ASPECT = 1.6f

/** A scanner on a phone that has a camera; null on one without (the app installs there too: its manifest does not require one). */
@Composable
actual fun rememberBarcodeScanner(): BarcodeScanner? {
    val context = LocalContext.current
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return null
    // Saved, so that a scan open when the phone is turned stays open: the camera is bound again, and the permission, once given, is not asked again.
    var open by rememberSaveable { mutableStateOf(false) }
    val scanner = remember(context) { CameraScanner(context) }
    val lifecycle = LocalLifecycleOwner.current
    // Read again on every resume: the camera may have been allowed in the system settings meanwhile.
    DisposableEffect(lifecycle, scanner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) scanner.readPermission() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    // What the question to Android is for, saved: when the phone is turned while it is up, the screen is made again but the
    // question is still Android's, and its answer comes to the new screen, which must not take it for another one's.
    var asked by rememberSaveable { mutableStateOf(Asked.NOTHING) }
    // The permission is asked at the first scan, not before; a refusal is said, and the next tap asks again where Android lets it.
    // The diary's scanner (issue 523) asks it for itself and gets the answer instead ([CameraScanner.askCamera]).
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scanner.readPermission()
        val reason = asked
        asked = Asked.NOTHING
        when (reason) {
            Asked.BY_SCREEN -> scanner.answered(granted)
            Asked.BY_SCAN -> if (granted) open = true else scanner.onResult?.invoke(ScanResult.Refused)
            // Nobody remembers asking (the process was made again): nothing waits for it.
            Asked.NOTHING -> Unit
        }
    }
    SideEffect {
        scanner.start = {
            // Read now, not remembered: the person may have allowed it in the settings since the last tap.
            scanner.readPermission()
            if (scanner.cameraAllowed) {
                open = true
            } else {
                asked = Asked.BY_SCAN
                permission.launch(Manifest.permission.CAMERA)
            }
        }
        scanner.ask = { onAnswer ->
            scanner.readPermission()
            when {
                scanner.cameraAllowed -> onAnswer(true)
                // The screen was made again while Android's question is up: wait for that answer, do not ask a second time.
                asked == Asked.BY_SCREEN || scanner.hasEarlyAnswer -> scanner.waitFor(onAnswer)
                else -> {
                    scanner.waitFor(onAnswer)
                    asked = Asked.BY_SCREEN
                    permission.launch(Manifest.permission.CAMERA)
                }
            }
        }
    }
    if (open) {
        ScanScreen(
            onResult = { result ->
                open = false
                scanner.onResult?.invoke(result)
            },
            onClose = { open = false },
        )
    }
    return scanner
}

/** Who Android's question about the camera was asked for. */
private enum class Asked { NOTHING, BY_SCAN, BY_SCREEN }

/** The scanner a screen holds: [start] is set by [rememberBarcodeScanner], which owns the state of the scan. */
private class CameraScanner(private val context: Context) : BarcodeScanner {
    override var onResult: ((ScanResult) -> Unit)? = null
    override var cameraAllowed by mutableStateOf(allowed())
        private set
    var start: () -> Unit = {}
    var ask: ((Boolean) -> Unit) -> Unit = { it(cameraAllowed) }

    /** Who waits for the answer to the permission asked by [askCamera]; null when none does (yet). */
    private var waiting: ((Boolean) -> Unit)? = null

    /** The answer that came before anyone waited for it: a screen made anew asks only after Android's answer may be in. */
    private var early: Boolean? = null
    val hasEarlyAnswer: Boolean get() = early != null

    fun waitFor(onAnswer: (Boolean) -> Unit) {
        val known = early
        early = null
        if (known != null) onAnswer(known) else waiting = onAnswer
    }

    fun answered(granted: Boolean) {
        val onAnswer = waiting
        waiting = null
        if (onAnswer != null) onAnswer(granted) else early = granted
    }

    override fun scan() = start()

    override fun askCamera(onAnswer: (Boolean) -> Unit) = ask(onAnswer)

    @Composable
    override fun Picture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) =
        CameraPicture(modifier, reading, torch, onRead, onTorch, onUnavailable)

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
 * The camera's preview filling [modifier], reading every frame it hands over while [reading]: each barcode read goes to
 * [onRead] on the main thread. [torch] lights the torch; [onTorch] says whether the camera has one once it is open, and
 * [onUnavailable] that it could not be opened. Neither the preview nor a frame is kept: a frame is read and dropped.
 */
@Composable
internal fun CameraPicture(modifier: Modifier, reading: Boolean, torch: Boolean, onRead: (String) -> Unit, onTorch: (Boolean) -> Unit, onUnavailable: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val read = rememberUpdatedState(onRead)
    val hasTorch = rememberUpdatedState(onTorch)
    val failed = rememberUpdatedState(onUnavailable)
    val reads = remember { AtomicBoolean(reading) }
    reads.set(reading)
    val preview = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(lifecycle) {
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val closed = AtomicBoolean(false)
        var provider: ProcessCameraProvider? = null
        val picture = Preview.Builder().build().apply { setSurfaceProvider(preview.surfaceProvider) }
        val frames = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply {
                setAnalyzer(executor) { frame ->
                    // A frame is read and dropped; while not reading it is dropped unread.
                    val digits = frame.use { if (reads.get()) BarcodeReader.read(it.luminance()) else null }
                    if (digits != null) main.execute { if (!closed.get() && reads.get()) read.value(digits) }
                }
            }
        val ready = ProcessCameraProvider.getInstance(context)
        ready.addListener({
            if (closed.get()) return@addListener
            try {
                provider = ready.get().also {
                    camera = it.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, picture, frames).also { bound ->
                        hasTorch.value(bound.cameraInfo.hasFlashUnit())
                    }
                }
            } catch (_: Exception) {
                failed.value()
            }
        }, main)
        onDispose {
            closed.set(true)
            frames.clearAnalyzer()
            provider?.unbind(picture, frames)
            executor.shutdown()
            camera = null
        }
    }
    DisposableEffect(camera, torch) {
        camera?.cameraControl?.enableTorch(torch)
        onDispose {}
    }
    AndroidView({ preview }, modifier)
}

/**
 * The scanner: the camera's preview over the whole screen, a frame to aim at, a line of help, a way back and, where the
 * phone has one, the torch. It reports the first barcode read and then closes: [onResult] once; [onClose] for the way back.
 */
@Composable
private fun ScanScreen(onResult: (ScanResult) -> Unit, onClose: () -> Unit) {
    val t = LocalStrings.current
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    // The first barcode ends the scan; one read after it, before the screen is gone, is not reported again.
    var done by remember { mutableStateOf(false) }
    fun report(result: ScanResult) {
        if (done) return
        done = true
        onResult(result)
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraPicture(
                Modifier.fillMaxSize(), reading = !done, torch = torch,
                onRead = { report(ScanResult.Read(it)) }, onTorch = { hasTorch = it }, onUnavailable = { report(ScanResult.Unavailable) },
            )
            // The frame is centred in what the help line leaves, so the two cannot overlap whatever the text's height.
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val frame = scanFrameSize(maxWidth.value, maxHeight.value)
                    // A dark ring around a white one: the frame shows on a white pack as well as on a black one.
                    Box(
                        Modifier.size(frame.width.dp, frame.height.dp)
                            .border(7.dp, Color.Black.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(2.dp).border(3.dp, Color.White, RoundedCornerShape(12.dp)),
                    )
                }
                Text(
                    t(IngredientsMsg.SCAN_HELP),
                    Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 32.dp, vertical = 16.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).padding(12.dp),
                    color = Color.White,
                )
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ScanControl(t(IngredientsMsg.SCAN_CLOSE), AppIcons.Close, lit = false, onClick = onClose)
                Box(Modifier.weight(1f))
                if (hasTorch) {
                    // On is told from off by the bolt struck through when off, an amber disc with a black ring instead of a dark one, and by what a screen reader says.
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

/**
 * A round button of the scanner, 48 dp, on a dark translucent disc so that it shows on any picture. When [lit] the disc is
 * amber with a black ring, which holds on a white picture as on a black one; off has a thin pale ring instead.
 */
@Composable
internal fun ScanControl(description: String, icon: ImageVector, lit: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp)
            .background(if (lit) TorchLit else Color.Black.copy(alpha = 0.6f), CircleShape)
            .border(if (lit) 3.dp else 1.dp, if (lit) Color.Black else Color.White.copy(alpha = 0.5f), CircleShape),
    ) {
        Icon(icon, description, tint = if (lit) Color.Black else Color.White)
    }
}

private val TorchLit = Color(0xFFFFC107)

/** The brightness of this frame, row by row without the padding the camera adds at the end of a row. */
private fun ImageProxy.luminance(): LuminanceImage {
    val plane = planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixels = ByteArray(width * height)
    for (y in 0 until height) {
        buffer.position(y * rowStride)
        buffer.get(pixels, y * width, width)
    }
    return LuminanceImage(width, height, pixels)
}
