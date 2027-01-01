package com.example.ringo.call

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import com.example.MainActivity
import com.example.R
import com.example.ringo.RingoApp
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.prefs.UserPrefs
import com.example.ui.theme.DeepSpaceNavy
import com.example.ui.theme.EmeraldSafe
import com.example.ui.theme.RingoCoral
import com.example.ui.theme.RingoTheme
import com.example.ui.theme.RingoViolet
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class IncomingCallActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var planId: Long = -1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenWindow()

        val app = applicationContext as RingoApp
        planId = intent.getLongExtra(CallScheduler.EXTRA_PLAN_ID, -1L)
        val isTestCall = intent.getBooleanExtra(CallScheduler.EXTRA_IS_TEST_CALL, false)
        val autoAnswer = intent.getBooleanExtra(CallScheduler.EXTRA_AUTO_ANSWER, false)

        var loadedPlan by mutableStateOf<CallPlanEntity?>(null)
        lifecycleScope.launch {
            loadedPlan = if (planId > 0L) app.container.repo.db.callPlanDao().getById(planId) else null
            val prefs = app.container.repo.prefs.current()
            if (autoAnswer) {
                answerCall(loadedPlan?.title ?: "Ringo Test Call", isTestCall)
            } else {
                startRingtoneAndVibration(prefs.ringtoneUri)
            }
        }

        setContent {
            val prefs by app.container.repo.prefs.prefsFlow.collectAsState(initial = UserPrefs())
            RingoTheme(themePreference = prefs.themePreference, appLanguage = prefs.uiLanguage) {
                val strings = LocalAppStrings.current
                val title = loadedPlan?.title ?: if (isTestCall) strings.testCallBtn else strings.appName
                val reason = loadedPlan?.goal ?: strings.appTagline

                IncomingCallView(
                    title = title,
                    reason = reason,
                    defaultSnoozeMin = prefs.snoozeMinutes,
                    onAnswer = { answerCall(title, isTestCall) },
                    onDecline = { declineCall(app, loadedPlan, isTestCall) },
                    onSnooze = { mins -> snoozeCall(app, loadedPlan, mins) }
                )
            }
        }
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(KeyguardManager::class.java)
            km?.requestDismissKeyguard(this, null)
        }
    }

    private fun startRingtoneAndVibration(uriStr: String) {
        runCatching {
            val uri = if (uriStr.isNotBlank()) Uri.parse(uriStr) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        }
        runCatching {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 500, 600), 0))
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
        val nm = getSystemService(NotificationManager::class.java)
        if (planId > 0L) nm?.cancel(3000 + (planId.toInt() % 500))
    }

    private fun answerCall(title: String, isTestCall: Boolean) {
        stopRinging()
        val serviceIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_START_CALL
            putExtra(CallScheduler.EXTRA_PLAN_ID, planId)
            putExtra(CallForegroundService.EXTRA_TITLE, title)
            if (isTestCall) {
                putExtra(
                    CallForegroundService.EXTRA_PROMPT,
                    "This is a test call from Ringo. Speak FIRST starting with \"Hi, I'm Ringo\", greet the user warmly, and confirm two-way audio works."
                )
            }
        }
        startForegroundService(serviceIntent)
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_active_call", true)
            }
        )
        finish()
    }

    private fun declineCall(app: RingoApp, plan: CallPlanEntity?, isTestCall: Boolean) {
        stopRinging()
        lifecycleScope.launch {
            if (!isTestCall && plan != null) {
                app.container.repo.db.callHistoryDao().insert(
                    CallHistoryEntity(
                        planId = plan.id,
                        title = plan.title,
                        startedAtEpochMs = System.currentTimeMillis(),
                        durationSec = 0,
                        outcome = "DECLINED",
                        summary = "Call declined by user.",
                        transcriptJson = "[]"
                    )
                )
                if (plan.retryCount < plan.maxRetries) {
                    val retryAt = System.currentTimeMillis() + plan.retryIntervalMinutes * 60_000L
                    val updated = plan.copy(
                        scheduledAtEpochMs = retryAt,
                        retryCount = plan.retryCount + 1,
                        status = "SNOOZED"
                    )
                    app.container.repo.db.callPlanDao().update(updated)
                    app.container.callScheduler.schedulePlan(updated)
                } else {
                    app.container.repo.db.callPlanDao().update(plan.copy(status = "MISSED"))
                    app.container.callScheduler.postMissedCallsNotification(1)
                }
            }
            finish()
        }
    }

    private fun snoozeCall(app: RingoApp, plan: CallPlanEntity?, minutes: Int) {
        stopRinging()
        lifecycleScope.launch {
            app.container.repo.prefs.update { it.copy(snoozeMinutes = minutes) }
            if (plan != null) {
                val updated = plan.copy(
                    scheduledAtEpochMs = System.currentTimeMillis() + minutes * 60_000L,
                    status = "SNOOZED"
                )
                app.container.repo.db.callPlanDao().update(updated)
                app.container.callScheduler.schedulePlan(updated)
            }
            finish()
        }
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun IncomingCallView(
    title: String,
    reason: String,
    defaultSnoozeMin: Int,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onSnooze: (Int) -> Unit
) {
    val strings = LocalAppStrings.current
    val transition = rememberInfiniteTransition(label = "ringPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(tween(1150, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseScale"
    )
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var showSnoozeSheet by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(DeepSpaceNavy, Color(0xFF1A1642), Color(0xFF0A0C18))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = RingoViolet.copy(alpha = 0.25f),
                    shape = CircleShape
                ) {
                    Text(
                        text = strings.incomingCallTitle,
                        color = Color(0xFFD7CBFF),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
                Spacer(Modifier.height(34.dp))

                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(216.dp)
                            .scale(pulse)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(RingoViolet.copy(alpha = 0.38f), RingoCoral.copy(alpha = 0.16f), Color.Transparent)
                                )
                            )
                    )
                    val previewPainter = if (LocalInspectionMode.current) {
                        painterResource(R.drawable.img_ringo_avatar_1798797408484)
                    } else null
                    AsyncImage(
                        model = R.drawable.img_ringo_avatar_1798797408484,
                        contentDescription = strings.appName,
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(152.dp)
                            .clip(CircleShape)
                    )
                }

                Spacer(Modifier.height(26.dp))
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        text = reason,
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showSnoozeSheet = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("incoming_snooze_btn")
                ) {
                    Icon(Icons.Default.Snooze, contentDescription = strings.snoozeBtn, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("${strings.snoozeBtn} (${defaultSnoozeMin}m)")
                }

                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
                    Text(strings.swipeToAnswerHint, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(
                            onClick = onDecline,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(74.dp)
                                .testTag("incoming_decline_btn")
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = strings.declineBtn, tint = Color.White, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(strings.declineBtn, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(
                            onClick = onAnswer,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldSafe),
                            shape = CircleShape,
                            modifier = Modifier
                                .offset { IntOffset(0, dragOffsetY.roundToInt()) }
                                .size(78.dp)
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (dragOffsetY < -110f) onAnswer()
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = { dragOffsetY = 0f }
                                    ) { _, dragAmount ->
                                        dragOffsetY = (dragOffsetY + dragAmount).coerceIn(-180f, 12f)
                                    }
                                }
                                .testTag("incoming_answer_btn")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = strings.answerBtn, tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(strings.answerBtn, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSnoozeSheet) {
        ModalBottomSheet(onDismissRequest = { showSnoozeSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(strings.snoozeSelectTitle, style = MaterialTheme.typography.titleLarge)
                val presets = listOf(5, 10, 15, 30, 60)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { min ->
                        FilterChip(
                            selected = defaultSnoozeMin == min,
                            onClick = {
                                showSnoozeSheet = false
                                onSnooze(min)
                            },
                            label = { Text("$min min") },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
