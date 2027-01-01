package com.example.ringo.wakeword

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ringo.RingoApp
import com.example.ringo.call.CallForegroundService
import com.example.ringo.call.CallScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class WakeWordService : Service() {

    companion object {
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _lastDetectedInfo = MutableStateFlow("")
        val lastDetectedInfo: StateFlow<String> = _lastDetectedInfo.asStateFlow()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null
    private var tts: TextToSpeech? = null
    private var lastTriggerEpochMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as RingoApp
        app.container.callScheduler.ensureNotificationChannels()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }

        val pi = PendingIntent.getActivity(
            this,
            601,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CallScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ringo Offline Wake Word Active")
            .setContentText("Listening offline on-device. No audio leaves your phone.")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(2003, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(2003, notif)
        }
        _running.value = true
        startListeningLoop(app)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startListeningLoop(app: RingoApp) {
        listenJob?.cancel()
        listenJob = scope.launch {
            val bufSize = WakeWordEngine.SAMPLE_RATE * 2 // 1.0 sec ring window (16-bit samples)
            val minBuf = AudioRecord.getMinBufferSize(
                WakeWordEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                WakeWordEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, bufSize)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                _running.value = false
                stopSelf()
                return@launch
            }
            rec.startRecording()
            val window = ShortArray(WakeWordEngine.SAMPLE_RATE) // 1s analysis chunk

            try {
                while (isActive) {
                    val prefs = app.container.repo.prefs.current()
                    if (!prefs.wakeWordEnabled) break
                    if (CallForegroundService.uiState.value.active) {
                        delay(800)
                        continue
                    }

                    var readTotal = 0
                    while (readTotal < window.size && isActive) {
                        val r = rec.read(window, readTotal, window.size - readTotal)
                        if (r > 0) readTotal += r else break
                    }

                    val features = app.container.wakeWordEngine.extractSpectralFeatures(window, readTotal)
                    if (features.size >= 6) {
                        val now = System.currentTimeMillis()
                        if (now - lastTriggerEpochMs >= prefs.wakeCooldownSec * 1000L) {
                            val dtwScore = app.container.wakeWordEngine.scoreAgainstCalibrations(features)
                            val threshold = (0.85f - prefs.wakeSensitivity * 0.30f)
                            if (dtwScore >= threshold) {
                                lastTriggerEpochMs = now
                                _lastDetectedInfo.value = "Detected calibrated '${prefs.wakePhrase}' (score ${(dtwScore * 100).toInt()}%)"
                                onWakeDetected(app, prefs.wakeReply, prefs.uiLanguage.aiSpeechLocale)
                            }
                        }
                    }

                    if (prefs.wakePowerSaverMode) {
                        delay(350)
                    }
                }
            } finally {
                runCatching { rec.stop(); rec.release() }
                _running.value = false
                stopSelf()
            }
        }
    }

    private fun onWakeDetected(app: RingoApp, wakeReply: String, localeTag: String) {
        app.container.logger.info("WakeWord", "Wake word triggered locally; opening Ringo live talk")
        tts?.shutdown()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setLanguage(Locale.forLanguageTag(localeTag))
                tts?.speak(wakeReply, TextToSpeech.QUEUE_FLUSH, null, "wake_reply")
            }
        }
        val callIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_START_CALL
            putExtra(CallForegroundService.EXTRA_TITLE, "Ringo Wake")
            putExtra(CallForegroundService.EXTRA_PROMPT, "User just woke you with the wake word. Acknowledge warmly and ask what they need.")
        }
        startForegroundService(callIntent)
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_active_call", true)
            }
        )
    }

    override fun onDestroy() {
        listenJob?.cancel()
        runCatching { tts?.stop(); tts?.shutdown() }
        _running.value = false
        super.onDestroy()
    }
}
