package dev.heyari.ari.devices

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors

/**
 * The text of the QR code in a greyscale image, a byte a pixel, rows
 * [rowStride] apart: what a camera frame's first plane holds. Null when
 * there's no code in it, which is most frames.
 */
fun decodeQr(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? {
    val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
    val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: ReaderException) {
        // No code in this frame, or one glimpsed at an angle or half out of
        // it: the next frame will do.
        null
    }
}

/**
 * The back camera's view, calling [onScanned] with the text of each QR code it
 * sees until it leaves the screen.
 */
@Composable
fun QrScanner(onScanned: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scanned by rememberUpdatedState(onScanned)
    val analysing = remember { Executors.newSingleThreadExecutor() }
    val preview = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val providing = ProcessCameraProvider.getInstance(context)
        providing.addListener({
            val provider = providing.get()
            val showing = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysing) { image -> analyse(image)?.let { text -> scanned(text) } } }
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, showing, analysis)
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            if (providing.isDone) providing.get().unbindAll()
            analysing.shutdown()
        }
    }
    AndroidView(factory = { preview }, modifier = modifier)
}

private fun analyse(image: ImageProxy): String? = image.use {
    val plane = it.planes[0]
    val buffer = plane.buffer
    val luminance = ByteArray(buffer.remaining()).also { bytes -> buffer.get(bytes) }
    decodeQr(luminance, plane.rowStride, it.width, it.height)
}
