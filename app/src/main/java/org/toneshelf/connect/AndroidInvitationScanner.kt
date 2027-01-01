package org.toneshelf.connect

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer
import java.util.concurrent.Executors

internal fun decodeQrFrame(buffer: ByteBuffer, width: Int, height: Int, stride: Int): String? {
    if (width <= 0 || height <= 0 || stride < width || buffer.remaining() < stride * (height - 1) + width) return null
    val pixels = ByteArray(buffer.remaining()).also { buffer.get(it) }
    val image = PlanarYUVLuminanceSource(pixels, stride, height, 0, 0, width, height, false)
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(image))).text
    } catch (_: ReaderException) { null }
}

@Composable
internal fun InvitationScanner(hub: LinkHub, close: () -> Unit, found: (Invitation) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access = it }
    LaunchedEffect(Unit) { if (!access) request.launch(Manifest.permission.CAMERA) }
    var error by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(hub.t("Сканировать QR-код", "Scan QR code")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (access && !error) {
                    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Color.Black),
                        contentAlignment = Alignment.Center) {
                        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize(.75f).border(2.dp, Color.White, RoundedCornerShape(20.dp)))
                    }
                    DisposableEffect(owner, view) {
                        var active = true
                        val executor = Executors.newSingleThreadExecutor()
                        val future = ProcessCameraProvider.getInstance(context)
                        var provider: ProcessCameraProvider? = null
                        val preview = Preview.Builder().build()
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        var last = 0L
                        analysis.setAnalyzer(executor) { image ->
                            try {
                                val now = System.nanoTime()
                                if (now - last < 140_000_000L) return@setAnalyzer
                                last = now
                                val y = image.planes[0]
                                val text = decodeQrFrame(y.buffer, image.width, image.height, y.rowStride) ?: return@setAnalyzer
                                val invite = invitation(text)
                                context.mainExecutor.execute {
                                    if (active) {
                                        if (invite == null) invalid = true
                                        else { active = false; found(invite) }
                                    }
                                }
                            } finally { image.close() }
                        }
                        future.addListener({
                            if (active) runCatching {
                                val cameras = future.get()
                                provider = cameras
                                preview.setSurfaceProvider(view.surfaceProvider)
                                val lens = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                                    CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                                cameras.bindToLifecycle(owner, lens, preview, analysis)
                            }.onFailure { error = true }
                        }, context.mainExecutor)
                        onDispose {
                            active = false
                            analysis.clearAnalyzer()
                            provider?.unbind(preview, analysis)
                            executor.shutdown()
                        }
                    }
                }
                Text(when {
                    !access -> hub.t("Разрешите доступ к камере или введите адрес вручную.", "Allow camera access or enter the address manually.")
                    error -> hub.t("Камера недоступна. Закройте другие приложения камеры и повторите.", "Camera unavailable. Close other camera apps and try again.")
                    invalid -> hub.t("Это не приглашение ToneShelf. Попробуйте другой код.", "This isn’t a ToneShelf invitation. Try another code.")
                    else -> hub.t("Наведите камеру на код комнаты или устройства.", "Point the camera at a room or device code.")
                })
            }
        },
        confirmButton = {
            if (!access || error) TextButton(onClick = { if (!access) request.launch(Manifest.permission.CAMERA) else error = false }) {
                Text(hub.t("Повторить", "Retry"))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(hub.t("Закрыть", "Close")) } }
    )
}
