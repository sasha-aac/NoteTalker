package com.notetalker.app.ui.sync

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.notetalker.app.logging.AppLogger
import java.util.concurrent.Executors

/** Decodes a QR code from the luminance (Y) plane of a camera frame, or returns null when none is found. */
private fun decodeQr(reader: QRCodeReader, proxy: androidx.camera.core.ImageProxy): String? {
    val plane = proxy.planes[0]
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
    return decodeQrLuma(reader, data, plane.rowStride, proxy.width, proxy.height)
}

internal fun decodeQrLuma(reader: QRCodeReader, data: ByteArray, rowStride: Int, width: Int, height: Int): String? {
    // The buffer's last row can be shorter than rowStride, so guard against a truncated frame.
    if (rowStride < width || data.size < rowStride * (height - 1) + width) return null
    val source = PlanarYUVLuminanceSource(data, rowStride, height, 0, 0, width, height, false)
    val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )
    return try {
        runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text }.getOrNull()
            // Light-on-dark codes (for example on a dark theme) are tried as a fallback.
            ?: runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source.invert())), hints).text }.getOrNull()
    } finally {
        reader.reset()
    }
}

/**
 * Full-screen QR scanner. [onCode] receives the raw QR text and returns an error message to keep scanning,
 * or null when the code was accepted (the dialog then closes). The camera is only opened while this is shown.
 */
@Composable
fun QrScannerDialog(onCode: (String) -> String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCode by rememberUpdatedState(onCode)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    var error by remember { mutableStateOf<String?>(null) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { QRCodeReader() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var lastRejected by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var accepted by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            provider?.unbindAll()
            executor.shutdown()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val cameraProvider = future.get()
                            provider = cameraProvider
                            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(executor) { proxy ->
                                val text = try {
                                    if (accepted) null else decodeQr(reader, proxy)
                                } finally {
                                    proxy.close()
                                }
                                if (text == null) return@setAnalyzer
                                // Results are handled on the main thread, where the rest of the UI state lives.
                                ContextCompat.getMainExecutor(ctx).execute {
                                    val now = System.currentTimeMillis()
                                    val prev = lastRejected
                                    if (accepted || (prev != null && prev.first == text && now - prev.second < 2_000)) return@execute
                                    val problem = currentOnCode(text)
                                    if (problem == null) {
                                        accepted = true
                                        currentOnDismiss()
                                    } else {
                                        lastRejected = text to now
                                        error = problem
                                    }
                                }
                            }
                            runCatching {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis,
                                )
                            }.onFailure { e ->
                                AppLogger.e("QrScanner", "Could not start camera", e)
                                error = "Could not open the camera"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                )
                Column(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(16.dp),
                ) {
                    Text(
                        "Scan the pairing code shown by the NoteTalker Firefox extension",
                        color = Color.White,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Text(
                            it,
                            color = Color(0xFFFFB4AB),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                ) { Text("Cancel", color = Color.White) }
            }
        }
    }
}
