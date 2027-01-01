package com.example.ringo.ui.call

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.ringo.ui.components.RingoGradientButton
import com.example.ringo.ui.components.RingoOrb
import com.example.ringo.ui.components.RingoStatusPill
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DeepSpaceNavy
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.RingoViolet
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

@Composable
fun TalkScreen(
    vm: RingoViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val strings = LocalAppStrings.current
    val callState by vm.activeCallState.collectAsStateWithLifecycle()
    val liveState by vm.liveSessionState.collectAsStateWithLifecycle()
    val turnPhase by vm.liveTurnPhase.collectAsStateWithLifecycle()
    val captions by vm.captions.collectAsStateWithLifecycle()
    val isMuted by vm.isMuted.collectAsStateWithLifecycle()
    val audioRoute by vm.audioRoute.collectAsStateWithLifecycle()
    val micAmp by vm.micAmplitude.collectAsStateWithLifecycle()
    val aiAmp by vm.aiAmplitude.collectAsStateWithLifecycle()
    val apiKeys by vm.apiKeys.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var textInput by remember { mutableStateOf("") }
    val captionListState = rememberLazyListState()

    LaunchedEffect(captions.size) {
        if (captions.isNotEmpty()) {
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
            .background(Brush.verticalGradient(listOf(DeepSpaceNavy, Color(0xFF151935), DeepSpaceNavy)))
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn, tint = Color.White)
                    }
                    Column {
                        Text(strings.navTalk, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(prefs.selectedLiveModel, color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.labelMedium)
                    }
                }
                RingoStatusPill(phase = if (callState.isOfflineFallback) LiveTurnPhase.OFFLINE else turnPhase)
            }

            if (apiKeys.none { it.enabled }) {
                RingoErrorBanner(
                    message = "No active Gemini API key configured. Add or enable one in Settings to talk live."
                )
            }

            if (liveState is LiveSessionState.Error) {
                RingoErrorBanner(
                    message = (liveState as LiveSessionState.Error).message,
                    retryLabel = strings.retryBtn,
                    onRetry = {
                        if (callState.active) vm.retryActiveCall() else vm.startImmediateLiveCall()
                    }
                )
            }

            if (callState.isOfflineFallback) {
                Surface(
                    color = Color(0xFF4F3800),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${strings.offlineModeBanner}\n${callState.offlineReason}",
                        color = Color(0xFFFFD166),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Center orb + optional camera + captions
            Column(
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RingoOrb(
                    phase = if (callState.isOfflineFallback) LiveTurnPhase.OFFLINE else turnPhase,
                    micAmplitude = micAmp,
                    aiAmplitude = aiAmp,
                    size = 152.dp,
                    contentDescription = strings.talkToRingoNow,
                    onClick = {
                        if (!callState.active) vm.startImmediateLiveCall() else vm.toggleMute()
                    },
                    modifier = Modifier.testTag("talk_orb")
                )

                if (!callState.active) {
                    RingoGradientButton(
                        text = strings.talkToRingoNow,
                        icon = Icons.Default.PlayArrow,
                        onClick = { vm.startImmediateLiveCall() },
                        modifier = Modifier.fillMaxWidth(0.76f).testTag("talk_start_btn")
                    )
                }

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
                                                val y = proxy.planes[0].buffer
                                                val u = proxy.planes[1].buffer
                                                val v = proxy.planes[2].buffer
                                                val nv21 = ByteArray(y.remaining() + u.remaining() + v.remaining())
                                                val yLen = y.remaining()
                                                val vLen = v.remaining()
                                                y.get(nv21, 0, yLen)
                                                v.get(nv21, yLen, vLen)
                                                u.get(nv21, yLen + vLen, u.remaining())
                                                val out = ByteArrayOutputStream()
                                                YuvImage(nv21, ImageFormat.NV21, proxy.width, proxy.height, null)
                                                    .compressToJpeg(Rect(0, 0, proxy.width, proxy.height), 50, out)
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
                        onDispose { runCatching { camFuture.get().unbindAll() } }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(20.dp))
                    ) {
                        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                        IconButton(
                            onClick = { CallForegroundService.setCameraSharing(true, !callState.usingFrontCamera) },
                            modifier = Modifier.align(Alignment.TopEnd)
                        ) {
                            Icon(Icons.Default.Cameraswitch, contentDescription = strings.switchCameraBtn, tint = Color.White)
                        }
                    }
                }

                // Live captions as chat bubbles
                LazyColumn(
                    state = captionListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (captions.isEmpty()) {
                        item {
                            Text(
                                text = if (callState.active) "Ringo is connecting and will speak first..." else "Tap the orb or Start to open a live two-way voice conversation.",
                                color = Color.White.copy(alpha = 0.65f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        items(captions) { line ->
                            val isRingo = line.speaker == "Ringo"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (isRingo) Arrangement.Start else Arrangement.End
                            ) {
                                Surface(
                                    color = if (isRingo) RingoViolet.copy(alpha = 0.25f) else ElectricTeal.copy(alpha = 0.20f),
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
                }
            }

            // Input & Audio Controls
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        placeholder = { Text("Type to Ringo...", color = Color.White.copy(alpha = 0.6f)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("talk_text_input")
                    )
                    IconButton(onClick = {
                        if (!callState.active) {
                            vm.startImmediateLiveCall(customPrompt = textInput)
                        } else {
                            vm.sendInCallText(textInput)
                        }
                        textInput = ""
                    }) {
                        Icon(Icons.Default.Send, contentDescription = "Send", tint = ElectricTeal)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = audioRoute == AudioRoute.SPEAKER,
                        onClick = { vm.setAudioRoute(AudioRoute.SPEAKER) },
                        leadingIcon = { Icon(Icons.Default.VolumeUp, contentDescription = strings.speakerBtn, modifier = Modifier.size(16.dp)) },
                        label = { Text(strings.speakerBtn, maxLines = 1) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = audioRoute == AudioRoute.EARPIECE,
                        onClick = { vm.setAudioRoute(AudioRoute.EARPIECE) },
                        leadingIcon = { Icon(Icons.Default.Hearing, contentDescription = strings.earpieceBtn, modifier = Modifier.size(16.dp)) },
                        label = { Text(strings.earpieceBtn, maxLines = 1) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = audioRoute == AudioRoute.BLUETOOTH,
                        onClick = { vm.setAudioRoute(AudioRoute.BLUETOOTH) },
                        leadingIcon = { Icon(Icons.Default.BluetoothAudio, contentDescription = strings.bluetoothBtn, modifier = Modifier.size(16.dp)) },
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
                    if (callState.active) {
                        Button(
                            onClick = { vm.endActiveCall() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                            shape = CircleShape,
                            modifier = Modifier.size(54.dp).testTag("talk_end_btn")
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = strings.endCallBtn, tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
