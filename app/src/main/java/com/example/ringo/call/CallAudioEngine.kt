package com.example.ringo.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.ringo.ai.PcmAudioChunk
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

enum class AudioRoute { EARPIECE, SPEAKER, BLUETOOTH }

data class AudioDiagnostics(
    val micPermissionGranted: Boolean = false,
    val audioRecordInitialized: Boolean = false,
    val audioTrackReady: Boolean = false,
    val aecActive: Boolean = false,
    val nsActive: Boolean = false,
    val agcActive: Boolean = false,
    val currentSampleRateOut: Int = 24_000,
    val streamVolume: Int = 0,
    val maxStreamVolume: Int = 0,
    val lastError: String = ""
)

/**
 * Handles bidirectional 16kHz PCM mic capture (with AEC, NoiseSuppressor, AGC, and smart echo guard),
 * lossless background-thread 24kHz PCM AudioTrack streaming, instant barge-in flush,
 * AudioFocus, Speaker/Earpiece/Bluetooth routing, real phone call interruption,
 * sequential offline WAV greeting + script playback, and on-device TTS fallback with language check.
 */
class CallAudioEngine(
    private val context: Context,
    private val logger: DiagnosticsLogger
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var currentOutRateHz: Int = 24_000
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    private var captureJob: Job? = null
    private var playbackJob: Job? = null
    private var offlineJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private var pcmPlayQueue = Channel<PcmAudioChunk>(Channel.UNLIMITED)
    @Volatile private var lastAiPlaybackMs: Long = 0L
    @Volatile private var aecEnabledHardware: Boolean = false

    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneListener: PhoneStateListener? = null

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _audioRoute = MutableStateFlow(AudioRoute.SPEAKER)
    val audioRoute: StateFlow<AudioRoute> = _audioRoute.asStateFlow()

    private val _micAmplitude = MutableStateFlow(0f)
    val micAmplitude: StateFlow<Float> = _micAmplitude.asStateFlow()

    private val _aiAmplitude = MutableStateFlow(0f)
    val aiAmplitude: StateFlow<Float> = _aiAmplitude.asStateFlow()

    private val _interruptedByPhoneCall = MutableStateFlow(false)
    val interruptedByPhoneCall: StateFlow<Boolean> = _interruptedByPhoneCall.asStateFlow()

    private val _audioDiagnostics = MutableStateFlow(refreshAudioDiag())
    val audioDiagnostics: StateFlow<AudioDiagnostics> = _audioDiagnostics.asStateFlow()

    private fun refreshAudioDiag(error: String = ""): AudioDiagnostics {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val streamType = AudioManager.STREAM_VOICE_CALL
        val vol = runCatching { audioManager?.getStreamVolume(streamType) ?: 0 }.getOrDefault(0)
        val maxVol = runCatching { audioManager?.getStreamMaxVolume(streamType) ?: 1 }.getOrDefault(1)
        return AudioDiagnostics(
            micPermissionGranted = granted,
            audioRecordInitialized = audioRecord?.state == AudioRecord.STATE_INITIALIZED,
            audioTrackReady = audioTrack?.state == AudioTrack.STATE_INITIALIZED,
            aecActive = aecEnabledHardware,
            nsActive = ns?.enabled == true,
            agcActive = agc?.enabled == true,
            currentSampleRateOut = currentOutRateHz,
            streamVolume = vol,
            maxStreamVolume = maxVol,
            lastError = error
        )
    }

    fun startAudioSession(onMicPcm16k: (ByteArray, Int) -> Unit) {
        stopOfflinePlaybackOnly()
        requestAudioFocus()
        startOutputTrack(24_000)
        applyAudioRoute(_audioRoute.value)
        registerPhoneCallListener()
        startPlaybackWorker()
        startMicCapture(onMicPcm16k)
        _audioDiagnostics.value = refreshAudioDiag()
    }

    fun startMicMonitorOnly(onSample: ((Float) -> Unit)? = null) {
        stopMicCaptureOnly()
        startMicCapture { pcm, len ->
            onSample?.invoke(computeRms(pcm, len))
        }
        _audioDiagnostics.value = refreshAudioDiag()
    }

    fun stopMicMonitorOnly() {
        stopMicCaptureOnly()
        _audioDiagnostics.value = refreshAudioDiag()
    }

    private fun requestAudioFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS) {
                    _isMuted.value = true
                    flushOutputAudio()
                }
            }
            .build()
        focusRequest = req
        audioManager?.requestAudioFocus(req)
        audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    @Synchronized
    private fun startOutputTrack(sampleRateHz: Int) {
        if (audioTrack != null && currentOutRateHz == sampleRateHz && audioTrack?.state == AudioTrack.STATE_INITIALIZED) {
            if (audioTrack?.playState != AudioTrack.PLAYSTATE_PLAYING) {
                runCatching { audioTrack?.play() }
            }
            return
        }
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        currentOutRateHz = sampleRateHz
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().apply {
                setVolume(AudioTrack.getMaxVolume())
                play()
            }
        logger.info("CallAudio", "AudioTrack started @ ${sampleRateHz}Hz minBuf=$minBuf")
    }

    private fun startPlaybackWorker() {
        playbackJob?.cancel()
        pcmPlayQueue.close()
        pcmPlayQueue = Channel(Channel.UNLIMITED)
        playbackJob = scope.launch {
            for (chunk in pcmPlayQueue) {
                if (_interruptedByPhoneCall.value) continue
                stopOfflinePlaybackOnly()
                if (chunk.sampleRateHz != currentOutRateHz || audioTrack == null) {
                    startOutputTrack(chunk.sampleRateHz)
                }
                val track = audioTrack ?: continue
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    runCatching { track.play() }
                }
                _aiAmplitude.value = computeRms(chunk.pcmBytes, chunk.pcmBytes.size)
                lastAiPlaybackMs = System.currentTimeMillis()
                var offset = 0
                while (offset < chunk.pcmBytes.size && isActive) {
                    val written = track.write(chunk.pcmBytes, offset, chunk.pcmBytes.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                    lastAiPlaybackMs = System.currentTimeMillis()
                }
                if (pcmPlayQueue.isEmpty) {
                    _aiAmplitude.value = 0f
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(onMicPcm16k: (ByteArray, Int) -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            logger.warn("CallAudio", "RECORD_AUDIO not granted; mic capture skipped")
            _audioDiagnostics.value = refreshAudioDiag("Microphone permission not granted")
            return
        }
        val minBuf = AudioRecord.getMinBufferSize(
            16_000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            16_000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 3
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            logger.error("CallAudio", "AudioRecord initialization failed")
            _audioDiagnostics.value = refreshAudioDiag("AudioRecord initialization failed")
            return
        }
        audioRecord = rec
        val sid = rec.audioSessionId
        aecEnabledHardware = false
        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(sid)?.apply {
                enabled = true
                aecEnabledHardware = enabled
            }
        }
        if (NoiseSuppressor.isAvailable()) {
            ns = NoiseSuppressor.create(sid)?.apply { enabled = true }
        }
        if (AutomaticGainControl.isAvailable()) {
            agc = AutomaticGainControl.create(sid)?.apply { enabled = true }
        }
        logger.info("CallAudio", "Mic started 16kHz mono AEC=$aecEnabledHardware NS=${ns?.enabled} AGC=${agc?.enabled}")

        rec.startRecording()
        captureJob = scope.launch {
            val buffer = ByteArray(2048) // ~64ms at 16kHz 16-bit mono
            while (isActive) {
                val read = rec.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val rms = computeRms(buffer, read)
                    _micAmplitude.value = rms
                    if (!_isMuted.value && !_interruptedByPhoneCall.value) {
                        val aiSpeakingNow = System.currentTimeMillis() - lastAiPlaybackMs < 300L
                        val outBytes = if (aiSpeakingNow && !aecEnabledHardware && _audioRoute.value == AudioRoute.SPEAKER && rms < 0.08f) {
                            // Soft attenuation only for quiet speaker bleed when hardware AEC is absent;
                            // real user speech (rms >= 0.08) still flows cleanly for natural barge-in.
                            attenuatePcm16(buffer, read, 0.25f)
                        } else {
                            buffer.copyOf(read)
                        }
                        onMicPcm16k(outBytes, read)
                    }
                }
            }
        }
    }

    fun enqueueOutputPcm(chunk: PcmAudioChunk) {
        if (_interruptedByPhoneCall.value) return
        pcmPlayQueue.trySend(chunk)
    }

    fun flushOutputAudio() {
        while (pcmPlayQueue.tryReceive().isSuccess) {
            // drain queued chunks immediately on barge-in
        }
        _aiAmplitude.value = 0f
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        }
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
    }

    fun applyAudioRoute(route: AudioRoute) {
        _audioRoute.value = route
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val targetType = when (route) {
                AudioRoute.SPEAKER -> AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                AudioRoute.EARPIECE -> AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                AudioRoute.BLUETOOTH -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }
            val device = am.availableCommunicationDevices.firstOrNull {
                it.type == targetType || (route == AudioRoute.BLUETOOTH && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
            if (device != null) {
                am.setCommunicationDevice(device)
            } else if (route == AudioRoute.SPEAKER) {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = true
            }
        } else {
            @Suppress("DEPRECATION")
            when (route) {
                AudioRoute.SPEAKER -> {
                    am.stopBluetoothSco()
                    am.isBluetoothScoOn = false
                    am.isSpeakerphoneOn = true
                }
                AudioRoute.EARPIECE -> {
                    am.stopBluetoothSco()
                    am.isBluetoothScoOn = false
                    am.isSpeakerphoneOn = false
                }
                AudioRoute.BLUETOOTH -> {
                    am.isSpeakerphoneOn = false
                    am.startBluetoothSco()
                    am.isBluetoothScoOn = true
                }
            }
        }
    }

    /**
     * Plays a short pleasant 440Hz->660Hz chime through the active AudioTrack so users can verify speaker output.
     */
    fun playSpeakerTestChime() {
        scope.launch {
            requestAudioFocus()
            if (audioTrack == null) startOutputTrack(24_000)
            applyAudioRoute(_audioRoute.value)
            startPlaybackWorker()
            val sampleRate = 24_000
            val samples = (sampleRate * 0.45).toInt()
            val pcm = ByteArray(samples * 2)
            for (i in 0 until samples) {
                val freq = if (i < samples / 2) 523.25 else 659.25
                val env = sin(PI * i / samples).toFloat()
                val s = (sin(2.0 * PI * freq * i / sampleRate) * 12_000.0 * env).toInt().coerceIn(-32767, 32767)
                pcm[i * 2] = (s and 0xFF).toByte()
                pcm[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
            }
            enqueueOutputPcm(PcmAudioChunk(pcm, sampleRate))
        }
    }

    /**
     * Plays a single saved WAV file cleanly (stopping any other audio first so voices never overlap).
     */
    suspend fun playWavFileBlocking(file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 44L) return@withContext false
        stopOfflinePlaybackOnly()
        flushOutputAudio()
        val done = CompletableDeferred<Boolean>()
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    runCatching { it.release() }
                    mediaPlayer = null
                    _aiAmplitude.value = 0f
                    done.complete(true)
                }
                setOnErrorListener { player, _, _ ->
                    runCatching { player.release() }
                    mediaPlayer = null
                    _aiAmplitude.value = 0f
                    done.complete(false)
                    true
                }
                prepare()
                _aiAmplitude.value = 0.55f
                start()
            }
            mediaPlayer = mp
        }.onFailure {
            logger.warn("CallAudio", "WAV playback failed for ${file.name}: ${it.message}")
            done.complete(false)
        }
        done.await()
    }

    /**
     * Offline call sequence:
     * 1. Play cached "Hi, I'm Ringo" greeting clip if present.
     * 2. Play saved Gemini TTS script WAV clip if present; otherwise fall back to on-device TTS
     *    (checking whether the requested language pack is installed).
     * Never plays live + offline voices simultaneously.
     */
    fun playOfflineCallSequence(
        greetingFile: File?,
        scriptWavFile: File?,
        scriptText: String,
        languageTag: String,
        onLanguageMissingNotice: (String) -> Unit = {}
    ) {
        offlineJob?.cancel()
        flushOutputAudio()
        stopOfflinePlaybackOnly()

        offlineJob = scope.launch {
            requestAudioFocus()
            var playedGreeting = false
            if (greetingFile != null && greetingFile.exists() && greetingFile.length() > 44L) {
                playedGreeting = playWavFileBlocking(greetingFile)
            }
            if (!isActive) return@launch

            if (scriptWavFile != null && scriptWavFile.exists() && scriptWavFile.length() > 44L) {
                val ok = playWavFileBlocking(scriptWavFile)
                if (ok) return@launch
            }

            val spokenText = if (playedGreeting) scriptText else "Hi, I'm Ringo. $scriptText"
            speakOnDeviceTtsBlocking(spokenText, languageTag, onLanguageMissingNotice)
        }
    }

    suspend fun speakOnDeviceTtsBlocking(
        text: String,
        languageTag: String,
        onLanguageMissingNotice: (String) -> Unit = {}
    ): Boolean = withContext(Dispatchers.Main) {
        stopOfflinePlaybackOnly()
        val done = CompletableDeferred<Boolean>()
        tts = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) {
                onLanguageMissingNotice("On-device Text-to-Speech engine unavailable.")
                done.complete(false)
                return@TextToSpeech
            }
            val engine = tts ?: run { done.complete(false); return@TextToSpeech }
            val locale = Locale.forLanguageTag(languageTag)
            val avail = engine.isLanguageAvailable(locale)
            if (avail == TextToSpeech.LANG_MISSING_DATA || avail == TextToSpeech.LANG_NOT_SUPPORTED) {
                onLanguageMissingNotice("Offline voice data for ${locale.displayLanguage} is not installed on this device; using English fallback.")
                engine.setLanguage(Locale.ENGLISH)
            } else {
                engine.setLanguage(locale)
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { _aiAmplitude.value = 0.5f }
                override fun onDone(utteranceId: String?) { _aiAmplitude.value = 0f; done.complete(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { _aiAmplitude.value = 0f; done.complete(false) }
            })
            val params = Bundle()
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "ringo_offline_${System.currentTimeMillis()}")
        }
        done.await()
    }

    fun stopOfflinePlaybackOnly() {
        offlineJob?.cancel()
        offlineJob = null
        runCatching { mediaPlayer?.stop(); mediaPlayer?.release() }
        mediaPlayer = null
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        _aiAmplitude.value = 0f
    }

    private fun stopMicCaptureOnly() {
        captureJob?.cancel()
        captureJob = null
        runCatching { aec?.release() }; aec = null
        runCatching { ns?.release() }; ns = null
        runCatching { agc?.release() }; agc = null
        runCatching { audioRecord?.stop(); audioRecord?.release() }; audioRecord = null
        aecEnabledHardware = false
        _micAmplitude.value = 0f
    }

    private fun registerPhoneCallListener() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val tm = telephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    val busy = state != TelephonyManager.CALL_STATE_IDLE
                    _interruptedByPhoneCall.value = busy
                    if (busy) flushOutputAudio()
                }
            }
            telephonyCallback = cb
            runCatching { tm.registerTelephonyCallback(context.mainExecutor, cb) }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    val busy = state != TelephonyManager.CALL_STATE_IDLE
                    _interruptedByPhoneCall.value = busy
                    if (busy) flushOutputAudio()
                }
            }
            legacyPhoneListener = listener
            @Suppress("DEPRECATION")
            runCatching { tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE) }
        }
    }

    fun stopAudioSession() {
        stopMicCaptureOnly()
        stopOfflinePlaybackOnly()
        playbackJob?.cancel()
        playbackJob = null
        pcmPlayQueue.close()
        runCatching { audioTrack?.stop(); audioTrack?.release() }; audioTrack = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (telephonyCallback as? TelephonyCallback)?.let { cb ->
                runCatching { telephonyManager?.unregisterTelephonyCallback(cb) }
            }
            runCatching { audioManager?.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            legacyPhoneListener?.let { l ->
                runCatching { telephonyManager?.listen(l, PhoneStateListener.LISTEN_NONE) }
            }
        }
        focusRequest?.let { runCatching { audioManager?.abandonAudioFocusRequest(it) } }
        runCatching { audioManager?.mode = AudioManager.MODE_NORMAL }
        _micAmplitude.value = 0f
        _aiAmplitude.value = 0f
        _audioDiagnostics.value = refreshAudioDiag()
    }

    private fun attenuatePcm16(pcm: ByteArray, length: Int, gain: Float): ByteArray {
        val out = pcm.copyOf(length)
        var i = 0
        while (i + 1 < length) {
            val sample = ((out[i + 1].toInt() shl 8) or (out[i].toInt() and 0xFF)).toShort()
            val scaled = (sample * gain).toInt().coerceIn(-32768, 32767)
            out[i] = (scaled and 0xFF).toByte()
            out[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    private fun computeRms(pcm16: ByteArray, length: Int): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val sample = ((pcm16[i + 1].toInt() shl 8) or (pcm16[i].toInt() and 0xFF)).toShort()
            val norm = sample / 32768.0
            sum += norm * norm
            count++
            i += 2
        }
        return if (count == 0) 0f else sqrt(sum / count).toFloat().coerceIn(0f, 1f)
    }
}
