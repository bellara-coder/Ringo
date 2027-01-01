package com.example.ringo.ui.call

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.ai.LiveSessionState
import com.example.ringo.ai.LiveTurnPhase
import com.example.ringo.call.AudioRoute
import com.example.ringo.call.CallForegroundService
import com.example.ringo.call.ScreenShareForegroundService
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoErrorBanner
import com.example.ringo.ui.components.RingoOrb
import com.example.ringo.ui.components.RingoStatusPill
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DeepSpaceNavy
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.RingoViolet
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

@Composable
fun ActiveCallScreen(vm: RingoViewModel) {
    val strings = LocalAppStrings.current
    val callState by vm.activeCallState.collectAsStateWithLifecycle()
    val liveState by vm.liveSessionState.collectAsStateWithLifecycle()
    val turnPhase by vm.liveTurnPhase.collectAsStateWithLifecycle()
    val captions by vm.captions.collectAsStateWithLifecycle()
    val isMuted by vm.isMuted.collectAsStateWithLifecycle()
    val audioRoute by vm.audioRoute.collectAsStateWithLifecycle()
    val micAmplitude by vm.micAmplitude.collectAsStateWithLifecycle()
    val aiAmplitude by vm.aiAmplitude.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showCaptions by remember { mutableStateOf(prefs.liveCaptionsDefault) }
    var textInput by remember { mutableStateOf("") }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var newTaskTitle by remember { mutableStateOf("") }
    val captionListState = rememberLazyListState()

    LaunchedEffect(captions.size) {
        if (captions.isNotEmpty() && showCaptions) {
            captionListState.animateScrollToItem(captions.lastIndex)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) CallForegroundService.setCameraSharing(true)
    }

    val screenShareLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            val svcIntent = Intent(context, ScreenShareForegroundService::class.java).apply {
                putExtra(ScreenShareForegroundService.EXTRA_RESULT_CODE, res.resultCode)
                putExtra(ScreenShareForegroundService.EXTRA_DATA_INTENT, res.data)
            }
            context.startForegroundService(svcIntent)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(DeepSpaceNavy, Color(0xFF171C3B), Color(0xFF0A0C18))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header + Live Indicators
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(callState.title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        RingoStatusPill(
                            phase = if (callState.isOfflineFallback) LiveTurnPhase.OFFLINE else turnPhase
                        )
                    }
                    Surface(color = Color.White.copy(alpha = 0.12f), shape = CircleShape) {
                        val mm = callState.elapsedSeconds / 60
                        val ss = callState.elapsedSeconds % 60
                        Text(
                            text = String.format("%02d:%02d", mm, ss),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                // Clear active privacy indicators whenever Mic / Camera / Screen is active
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isMuted && !callState.isOfflineFallback) {
                        Surface(color = ElectricTeal.copy(alpha = 0.2f), shape = CircleShape) {
                            Text("MIC LIVE", color = ElectricTeal, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                        }
                    }
                    if (callState.cameraSharing) {
                        Surface(
                            color = CrimsonAlert.copy(alpha = 0.25f),
                            shape = CircleShape,
                            onClick = { CallForegroundService.setCameraSharing(false) }
                        ) {
                            Text("${strings.cameraSharingActive} • ${strings.stopSharingBtn}", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                    if (callState.screenSharing) {
                        Surface(
                            color = CrimsonAlert.copy(alpha = 0.25f),
                            shape = CircleShape,
                            onClick = { context.stopService(Intent(context, ScreenShareForegroundService::class.java)) }
                        ) {
                            Text("${strings.screenSharingActive} • ${strings.stopSharingBtn}", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }

                if (liveState is LiveSessionState.Error && !callState.isOfflineFallback) {
                    RingoErrorBanner(
                        message = (liveState as LiveSessionState.Error).message,
                        retryLabel = strings.retryBtn,
                        onRetry = { vm.retryActiveCall() }
                    )
                }

                if (callState.isOfflineFallback) {
                    Surface(
                        color = Color(0xFF4F3800),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${strings.offlineModeBanner}\n${callState.offlineReason}\n\n\"${callState.offlineScriptText}\"",
                            color = Color(0xFFFFD166),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Center Reactive Orb + Optional Camera Preview + Captions Bubbles
            Column(
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RingoOrb(
                    phase = if (callState.isOfflineFallback) LiveTurnPhase.OFFLINE else turnPhase,
                    micAmplitude = micAmplitude,
                    aiAmplitude = aiAmplitude,
                    size = if (callState.cameraSharing) 96.dp else 132.dp,
                    contentDescription = callState.title
                )

                if (callState.cameraSharing) {
                    val previewView = remember { PreviewView(context) }
                    val executor = remember { Executors.newSingleThreadExecutor() }
                    DisposableEffect(callState.usingFrontCamera) {
                        val camFuture = ProcessCameraProvider.getInstance(context)
                        camFuture.addListener({
                            val provider = camFuture.get()
                            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                            var lastSent = 0L
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build().apply {
                                    setAnalyzer(executor) { proxy ->
                                        val now = System.currentTimeMillis()
                                        if (now - lastSent >= 1000L) {
                                            lastSent = now
                                            runCatching {
                                                val yBuffer = proxy.planes[0].buffer
                                                val uBuffer = proxy.planes[1].buffer
                                                val vBuffer = proxy.planes[2].buffer
                                                val ySize = yBuffer.remaining()
                                                val uSize = uBuffer.remaining()
                                                val vSize = vBuffer.remaining()
                                                val nv21 = ByteArray(ySize + uSize + vSize)
                                                yBuffer.get(nv21, 0, ySize)
                                                vBuffer.get(nv21, ySize, vSize)
                                                uBuffer.get(nv21, ySize + vSize, uSize)
                                                val yuv = YuvImage(nv21, ImageFormat.NV21, proxy.width, proxy.height, null)
                                                val out = ByteArrayOutputStream()
                                                yuv.compressToJpeg(Rect(0, 0, proxy.width, proxy.height), 50, out)
                                                vm.container.liveClient.sendVideoJpegFrame(out.toByteArray())
                                            }
                                        }
                                        proxy.close()
                                    }
                                }
                            val selector = if (callState.usingFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                            runCatching {
                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                            }
                        }, ContextCompat.getMainExecutor(context))
                        onDispose {
                            runCatching { camFuture.get().unbindAll() }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(20.dp))
                    ) {
                        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                        IconButton(
                            onClick = { CallForegroundService.setCameraSharing(true, !callState.usingFrontCamera) },
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        ) {
                            Icon(Icons.Default.Cameraswitch, contentDescription = strings.switchCameraBtn, tint = Color.White)
                        }
                    }
                }

                if (showCaptions) {
                    LazyColumn(
                        state = captionListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(captions) { line ->
                            val isRingo = line.speaker == "Ringo"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isRingo) Arrangement.Start else Arrangement.End
                            ) {
                                Surface(
                                    color = if (isRingo) RingoViolet.copy(alpha = 0.28f) else ElectricTeal.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth(0.84f)
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(
                                            text = line.speaker,
                                            color = if (isRingo) Color(0xFFD7CBFF) else ElectricTeal,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(line.text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }

            // Bottom Controls
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("Type during call...", color = Color.White.copy(alpha = 0.6f)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        vm.sendInCallText(textInput)
                        textInput = ""
                    }) {
                        Icon(Icons.Default.Send, contentDescription = "Send", tint = ElectricTeal)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = audioRoute == AudioRoute.SPEAKER,
                        onClick = { vm.setAudioRoute(AudioRoute.SPEAKER) },
                        leadingIcon = { Icon(Icons.Default.VolumeUp, contentDescription = strings.speakerBtn, modifier = Modifier.size(18.dp)) },
                        label = { Text(strings.speakerBtn, maxLines = 1) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = audioRoute == AudioRoute.EARPIECE,
                        onClick = { vm.setAudioRoute(AudioRoute.EARPIECE) },
                        leadingIcon = { Icon(Icons.Default.Hearing, contentDescription = strings.earpieceBtn, modifier = Modifier.size(18.dp)) },
                        label = { Text(strings.earpieceBtn, maxLines = 1) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = audioRoute == AudioRoute.BLUETOOTH,
                        onClick = { vm.setAudioRoute(AudioRoute.BLUETOOTH) },
                        leadingIcon = { Icon(Icons.Default.BluetoothAudio, contentDescription = strings.bluetoothBtn, modifier = Modifier.size(18.dp)) },
                        label = { Text(strings.bluetoothBtn, maxLines = 1) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.toggleMute() }) {
                        Icon(
                            if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = strings.muteBtn,
                            tint = if (isMuted) CrimsonAlert else Color.White
                        )
                    }
                    IconButton(onClick = { showCaptions = !showCaptions }) {
                        Icon(
                            Icons.Default.ClosedCaption,
                            contentDescription = strings.captionsLabel,
                            tint = if (showCaptions) ElectricTeal else Color.White.copy(alpha = 0.6f)
                        )
                    }
                    IconButton(onClick = {
                        if (callState.cameraSharing) {
                            CallForegroundService.setCameraSharing(false)
                        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            CallForegroundService.setCameraSharing(true)
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }) {
                        Icon(
                            if (callState.cameraSharing) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            contentDescription = strings.cameraShareBtn,
                            tint = if (callState.cameraSharing) ElectricTeal else Color.White
                        )
                    }
                    IconButton(onClick = {
                        if (callState.screenSharing) {
                            context.stopService(Intent(context, ScreenShareForegroundService::class.java))
                        } else {
                            val mpm = context.getSystemService(MediaProjectionManager::class.java)
                            mpm?.let { screenShareLauncher.launch(it.createScreenCaptureIntent()) }
                        }
                    }) {
                        Icon(
                            if (callState.screenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                            contentDescription = strings.screenShareBtn,
                            tint = if (callState.screenSharing) CrimsonAlert else Color.White
                        )
                    }
                    IconButton(onClick = { showAddTaskDialog = true }) {
                        Icon(Icons.Default.AddTask, contentDescription = strings.addTaskInCallBtn, tint = Color(0xFFFFD166))
                    }
                    Button(
                        onClick = { vm.endActiveCall() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("active_call_end_btn")
                    ) {
                        Icon(Icons.Default.CallEnd, contentDescription = strings.endCallBtn, tint = Color.White)
                    }
                }
            }
        }
    }

    if (showAddTaskDialog) {
        AlertDialog(
            onDismissRequest = { showAddTaskDialog = false },
            title = { Text(strings.addTaskInCallBtn) },
            text = {
                OutlinedTextField(
                    value = newTaskTitle,
                    onValueChange = { newTaskTitle = it },
                    label = { Text(strings.askAnythingHint) }
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.createPlanFromInput(newTaskTitle)
                    newTaskTitle = ""
                    showAddTaskDialog = false
                }) { Text(strings.saveBtn) }
            },
            dismissButton = {
                TextButton(onClick = { showAddTaskDialog = false }) { Text(strings.cancelBtn) }
            }
        )
    }
}
