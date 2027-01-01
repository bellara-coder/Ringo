package com.example.ringo.ai

import android.util.Base64
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed class LiveSessionState {
    data object Disconnected : LiveSessionState()
    data object Connecting : LiveSessionState()
    data object SetupComplete : LiveSessionState()
    data object Reconnecting : LiveSessionState()
    data class Error(val message: String, val code: Int = 0) : LiveSessionState()
}

enum class LiveTurnPhase {
    IDLE, CONNECTING, LISTENING, THINKING, SPEAKING, RECONNECTING, OFFLINE, ERROR
}

@Serializable
data class CaptionLine(
    val speaker: String, // "User" or "Ringo"
    val text: String,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

data class LiveToolCall(
    val callId: String,
    val name: String,
    val argsJson: String
)

data class PcmAudioChunk(
    val pcmBytes: ByteArray,
    val sampleRateHz: Int = 24_000
)

@Serializable
data class LiveSetupOptions(
    val includeSpeechConfig: Boolean = true,
    val includeSystemInstruction: Boolean = true,
    val includeInputTranscription: Boolean = true,
    val includeOutputTranscription: Boolean = true,
    val includeContextCompression: Boolean = true,
    val includeSessionResumption: Boolean = true,
    val includeTools: Boolean = true,
    val useAudioFieldInRealtimeInput: Boolean = true
) {
    fun summary(): String = buildList {
        add("AUDIO")
        if (includeSpeechConfig) add("voice")
        if (includeSystemInstruction) add("sysInst")
        if (includeInputTranscription) add("inTrans")
        if (includeOutputTranscription) add("outTrans")
        if (includeContextCompression) add("compress")
        if (includeSessionResumption) add("resume")
        if (includeTools) add("tools")
        add(if (useAudioFieldInRealtimeInput) "rt.audio" else "rt.mediaChunks")
    }.joinToString("+")

    fun stepDown(reason: String = ""): LiveSetupOptions? {
        val lower = reason.lowercase()
        if (lower.contains("tool") && includeTools) return copy(includeTools = false)
        if (lower.contains("compression") && includeContextCompression) return copy(includeContextCompression = false)
        if (lower.contains("resumption") && includeSessionResumption) return copy(includeSessionResumption = false)
        if (lower.contains("transcription") && (includeInputTranscription || includeOutputTranscription)) {
            return copy(includeInputTranscription = false, includeOutputTranscription = false)
        }
        if (lower.contains("speech") || lower.contains("voice")) {
            if (includeSpeechConfig) return copy(includeSpeechConfig = false)
        }
        return when {
            includeTools -> copy(includeTools = false)
            includeContextCompression || includeSessionResumption ->
                copy(includeContextCompression = false, includeSessionResumption = false)
            includeInputTranscription || includeOutputTranscription ->
                copy(includeInputTranscription = false, includeOutputTranscription = false)
            includeSpeechConfig -> copy(includeSpeechConfig = false)
            includeSystemInstruction -> copy(includeSystemInstruction = false)
            else -> null
        }
    }
}

@Serializable
data class LiveModelCompatibility(
    val modelId: String,
    val compatible: Boolean,
    val reason: String,
    val workingOptions: LiveSetupOptions = LiveSetupOptions(),
    val latencyMs: Long = 0L,
    val testedAtEpochMs: Long = System.currentTimeMillis()
)

data class LiveDiagnosticsSnapshot(
    val modelId: String = "",
    val keyLast4: String = "",
    val endpoint: String = GeminiLiveClient.WS_URL,
    val connectionState: String = "Disconnected",
    val turnPhase: LiveTurnPhase = LiveTurnPhase.IDLE,
    val setupConfirmed: Boolean = false,
    val setupLatencyMs: Long = 0L,
    val activeOptions: String = "",
    val audioChunksSent: Int = 0,
    val audioBytesSent: Long = 0L,
    val audioChunksReceived: Int = 0,
    val audioBytesReceived: Long = 0L,
    val lastCloseCode: Int = 0,
    val lastCloseReason: String = "",
    val lastError: String = ""
)

/**
 * Official Gemini Multimodal Live API WebSocket client (BidiGenerateContent v1beta).
 * - Sends `setup` first with `models/<id>` and waits strictly for `setupComplete`.
 * - Handles both text and binary WebSocket frames (`ByteString`).
 * - Streams 16kHz mono PCM via `realtimeInput.audio` (with automatic `mediaChunks` fallback if needed).
 * - Lossless 24kHz PCM delivery via UNLIMITED Channel so no output audio chunk is ever dropped.
 * - Handles `turnComplete`, `interrupted`, `goAway`, `error`, WebSocket close codes, and session resumption.
 * - Adaptive per-model `setup` compatibility downgrade + live model probe.
 */
class GeminiLiveClient(
    private val logger: DiagnosticsLogger,
    private val wsUrl: String = WS_URL
) {
    companion object {
        const val WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val SETUP_TIMEOUT_MS = 10_000L
        private const val MAX_TRANSIENT_RECONNECTS = 3
        private val SAMPLE_RATE_REGEX = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var resumptionHandle: String? = null
    private var lastConfig: SetupConfig? = null
    private var intentionalClose = false
    private val setupConfirmed = AtomicBoolean(false)
    private val reconnectAttempts = AtomicInteger(0)
    private var setupTimeoutJob: Job? = null
    private var socketOpenedAtMs = 0L
    private var currentOptions = LiveSetupOptions()
    private val cachedModelOptions = mutableMapOf<String, LiveSetupOptions>()
    private var pendingHiddenTrigger: String? = null
    private var lastTurnHadOutputTranscription = false

    private val _state = MutableStateFlow<LiveSessionState>(LiveSessionState.Disconnected)
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    private val _turnPhase = MutableStateFlow(LiveTurnPhase.IDLE)
    val turnPhase: StateFlow<LiveTurnPhase> = _turnPhase.asStateFlow()

    private val _diagnostics = MutableStateFlow(LiveDiagnosticsSnapshot())
    val diagnostics: StateFlow<LiveDiagnosticsSnapshot> = _diagnostics.asStateFlow()

    // UNLIMITED channel ensures zero output PCM frames are dropped when AI sends fast audio bursts
    private val audioOutChannel = Channel<PcmAudioChunk>(Channel.UNLIMITED)
    val audioOutFlow: Flow<PcmAudioChunk> = audioOutChannel.receiveAsFlow()

    private val _bargeInEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val bargeInEvent: SharedFlow<Unit> = _bargeInEvent.asSharedFlow()

    private val _captions = MutableStateFlow<List<CaptionLine>>(emptyList())
    val captions: StateFlow<List<CaptionLine>> = _captions.asStateFlow()

    private val _toolCalls = MutableSharedFlow<LiveToolCall>(extraBufferCapacity = 16)
    val toolCalls: SharedFlow<LiveToolCall> = _toolCalls.asSharedFlow()

    data class SetupConfig(
        val apiKey: String,
        val modelId: String,
        val voiceName: String,
        val systemInstruction: String,
        val initialHiddenTrigger: String? = null,
        val initialOptions: LiveSetupOptions? = null
    )

    fun setOfflinePhase(reason: String = "") {
        _turnPhase.value = LiveTurnPhase.OFFLINE
        _diagnostics.value = _diagnostics.value.copy(
            turnPhase = LiveTurnPhase.OFFLINE,
            connectionState = "Offline",
            lastError = reason
        )
    }

    fun registerKnownWorkingOptions(modelId: String, options: LiveSetupOptions) {
        cachedModelOptions[modelId.removePrefix("models/")] = options
    }

    fun connect(config: SetupConfig, resetTranscript: Boolean = true) {
        intentionalClose = false
        setupConfirmed.set(false)
        reconnectAttempts.set(0)
        lastConfig = config
        val cleanModel = config.modelId.removePrefix("models/")
        currentOptions = config.initialOptions ?: cachedModelOptions[cleanModel] ?: LiveSetupOptions()
        pendingHiddenTrigger = config.initialHiddenTrigger
        if (resetTranscript) {
            _captions.value = emptyList()
            resumptionHandle = null
        }
        _diagnostics.value = LiveDiagnosticsSnapshot(
            modelId = cleanModel,
            keyLast4 = config.apiKey.takeLast(4),
            connectionState = "Connecting",
            turnPhase = LiveTurnPhase.CONNECTING,
            activeOptions = currentOptions.summary()
        )
        openSocket(config, currentOptions)
    }

    private fun openSocket(config: SetupConfig, options: LiveSetupOptions) {
        setupTimeoutJob?.cancel()
        webSocket?.cancel()
        setupConfirmed.set(false)
        currentOptions = options
        val cleanModel = config.modelId.removePrefix("models/")
        val reconnecting = resumptionHandle != null || reconnectAttempts.get() > 0
        _state.value = if (reconnecting) LiveSessionState.Reconnecting else LiveSessionState.Connecting
        _turnPhase.value = if (reconnecting) LiveTurnPhase.RECONNECTING else LiveTurnPhase.CONNECTING
        _diagnostics.value = _diagnostics.value.copy(
            modelId = cleanModel,
            connectionState = if (reconnecting) "Reconnecting" else "Connecting",
            turnPhase = _turnPhase.value,
            setupConfirmed = false,
            activeOptions = options.summary()
        )

        val request = Request.Builder()
            .url("$wsUrl?key=${config.apiKey.trim()}")
            .build()

        logger.info("GeminiLive", "[WS_CONNECT] model=models/$cleanModel opts=${options.summary()} resume=${resumptionHandle != null}")
        webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socketOpenedAtMs = System.currentTimeMillis()
                logger.info("GeminiLive", "[WS_OPEN] HTTP ${response.code}; sending setup first")
                val setupJson = buildSetupJson(config, cleanModel, resumptionHandle, options)
                val sent = webSocket.send(setupJson)
                logger.info("GeminiLive", "[SETUP_SENT] ok=$sent len=${setupJson.length}")
                _diagnostics.value = _diagnostics.value.copy(connectionState = "Awaiting setupComplete")

                setupTimeoutJob?.cancel()
                setupTimeoutJob = scope.launch {
                    delay(SETUP_TIMEOUT_MS)
                    if (!setupConfirmed.get() && !intentionalClose) {
                        val msg = "Setup timed out after ${SETUP_TIMEOUT_MS / 1000}s (no setupComplete from models/$cleanModel)"
                        logger.error("GeminiLive", "[SETUP_TIMEOUT] $msg")
                        emitError(msg, 408)
                        webSocket.close(1000, "Setup timeout")
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncomingJson(text, config, cleanModel, isBinary = false)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingJson(bytes.utf8(), config, cleanModel, isBinary = true)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                setupTimeoutJob?.cancel()
                setupConfirmed.set(false)
                val code = response?.code ?: 0
                val bodyHint = runCatching { response?.body?.string()?.take(200) }.getOrNull().orEmpty()
                val msg = buildString {
                    append(t.message ?: "WebSocket failure")
                    if (bodyHint.isNotBlank()) append(" ($bodyHint)")
                }
                logger.error("GeminiLive", "[WS_FAILURE] code=$code msg=$msg")
                _diagnostics.value = _diagnostics.value.copy(
                    lastCloseCode = code,
                    lastCloseReason = msg,
                    lastError = msg
                )
                if (!intentionalClose) {
                    if (code == 401 || code == 403 || code == 429 || code == 400 || code == 404) {
                        emitError("HTTP $code: $msg", code)
                    } else {
                        attemptReconnect(config, code, msg)
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                setupTimeoutJob?.cancel()
                val wasSetupConfirmed = setupConfirmed.getAndSet(false)
                logger.warn("GeminiLive", "[WS_CLOSED] code=$code reason='$reason' wasSetup=$wasSetupConfirmed")
                _diagnostics.value = _diagnostics.value.copy(
                    lastCloseCode = code,
                    lastCloseReason = reason
                )
                if (intentionalClose || code == 1000) {
                    _state.value = LiveSessionState.Disconnected
                    if (_turnPhase.value != LiveTurnPhase.ERROR && _turnPhase.value != LiveTurnPhase.OFFLINE) {
                        _turnPhase.value = LiveTurnPhase.IDLE
                    }
                    return
                }

                // If server rejected setup options (1007 Invalid Argument / 1003 Unsupported), step down options and retry
                if (!wasSetupConfirmed && (code == 1007 || code == 1003 || code == 1008)) {
                    if (resumptionHandle != null && code == 1008) {
                        logger.warn("GeminiLive", "[RESUME_CLEAR] Clearing expired handle after 1008")
                        resumptionHandle = null
                        openSocket(config, options)
                        return
                    }
                    val reduced = options.stepDown(reason)
                    if (reduced != null) {
                        logger.warn("GeminiLive", "[SETUP_STEPDOWN] ${options.summary()} -> ${reduced.summary()} because: $reason")
                        openSocket(config, reduced)
                        return
                    }
                    emitError("Model '$cleanModel' rejected setup (WS $code: ${reason.ifBlank { "unsupported configuration" }})", code)
                    return
                }

                if (code == 1008 && resumptionHandle != null) {
                    resumptionHandle = null
                    attemptReconnect(config, code, reason)
                } else if (code == 1008 || code == 1002) {
                    emitError("WS $code: ${reason.ifBlank { "Policy/protocol error" }}", code)
                } else {
                    attemptReconnect(config, code, reason)
                }
            }
        })
    }

    private fun emitError(message: String, code: Int) {
        _state.value = LiveSessionState.Error(message, code)
        _turnPhase.value = LiveTurnPhase.ERROR
        _diagnostics.value = _diagnostics.value.copy(
            connectionState = "Error ($code)",
            turnPhase = LiveTurnPhase.ERROR,
            lastError = message,
            lastCloseCode = if (code != 0) code else _diagnostics.value.lastCloseCode
        )
    }

    private fun attemptReconnect(config: SetupConfig, code: Int, reason: String) {
        val attempt = reconnectAttempts.incrementAndGet()
        if (attempt > MAX_TRANSIENT_RECONNECTS) {
            emitError("Connection lost after $MAX_TRANSIENT_RECONNECTS retries (WS $code: ${reason.ifBlank { "network/server drop" }})", code)
            return
        }
        scope.launch {
            _state.value = LiveSessionState.Reconnecting
            _turnPhase.value = LiveTurnPhase.RECONNECTING
            _diagnostics.value = _diagnostics.value.copy(
                connectionState = "Reconnecting ($attempt/$MAX_TRANSIENT_RECONNECTS)",
                turnPhase = LiveTurnPhase.RECONNECTING
            )
            delay(1000L * attempt)
            if (!intentionalClose) {
                openSocket(config, currentOptions)
            }
        }
    }

    fun sendPcmAudio(pcm16kMono: ByteArray, length: Int = pcm16kMono.size) {
        if (!setupConfirmed.get() || length <= 0) return
        val b64 = Base64.encodeToString(pcm16kMono, 0, length, Base64.NO_WRAP)
        val msg = if (currentOptions.useAudioFieldInRealtimeInput) {
            buildJsonObject {
                put("realtimeInput", buildJsonObject {
                    put("audio", buildJsonObject {
                        put("mimeType", "audio/pcm;rate=16000")
                        put("data", b64)
                    })
                })
            }.toString()
        } else {
            buildJsonObject {
                put("realtimeInput", buildJsonObject {
                    put("mediaChunks", buildJsonArray {
                        add(buildJsonObject {
                            put("mimeType", "audio/pcm;rate=16000")
                            put("data", b64)
                        })
                    })
                })
            }.toString()
        }
        val sent = webSocket?.send(msg) == true
        if (sent) {
            val prev = _diagnostics.value
            _diagnostics.value = prev.copy(
                audioChunksSent = prev.audioChunksSent + 1,
                audioBytesSent = prev.audioBytesSent + length
            )
        }
    }

    fun sendVideoJpegFrame(jpegBytes: ByteArray) {
        if (!setupConfirmed.get() || jpegBytes.isEmpty()) return
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val msg = buildJsonObject {
            put("realtimeInput", buildJsonObject {
                put("video", buildJsonObject {
                    put("mimeType", "image/jpeg")
                    put("data", b64)
                })
            })
        }.toString()
        webSocket?.send(msg)
    }

    /**
     * Sends a user text message and shows it in the chat captions.
     */
    fun sendTextMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        appendCaption("User", clean, mergeRecent = false)
        sendClientContentTurn(clean)
    }

    /**
     * Triggers the AI's first turn (e.g. "Hi, I'm Ringo" + script) without adding a fake User caption bubble.
     */
    fun sendHiddenTurnTrigger(instruction: String) {
        val clean = instruction.trim()
        if (clean.isBlank()) return
        if (!setupConfirmed.get()) {
            pendingHiddenTrigger = clean
            return
        }
        sendClientContentTurn(clean)
    }

    private fun sendClientContentTurn(text: String) {
        if (!setupConfirmed.get()) return
        _turnPhase.value = LiveTurnPhase.THINKING
        _diagnostics.value = _diagnostics.value.copy(turnPhase = LiveTurnPhase.THINKING)
        val msg = buildJsonObject {
            put("clientContent", buildJsonObject {
                put("turns", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", text) })
                        })
                    })
                })
                put("turnComplete", true)
            })
        }.toString()
        val ok = webSocket?.send(msg) == true
        logger.info("GeminiLive", "[CLIENT_CONTENT_SENT] ok=$ok chars=${text.length}")
    }

    fun sendToolResponse(callId: String, name: String, resultJson: String) {
        if (!setupConfirmed.get()) return
        val msg = buildJsonObject {
            put("toolResponse", buildJsonObject {
                put("functionResponses", buildJsonArray {
                    add(buildJsonObject {
                        put("id", callId)
                        put("name", name)
                        put("response", buildJsonObject {
                            put("result", resultJson)
                        })
                    })
                })
            })
        }.toString()
        webSocket?.send(msg)
    }

    fun disconnect() {
        intentionalClose = true
        setupTimeoutJob?.cancel()
        setupConfirmed.set(false)
        pendingHiddenTrigger = null
        webSocket?.close(1000, "Call ended")
        webSocket = null
        _state.value = LiveSessionState.Disconnected
        _turnPhase.value = LiveTurnPhase.IDLE
        _diagnostics.value = _diagnostics.value.copy(connectionState = "Disconnected", turnPhase = LiveTurnPhase.IDLE)
    }

    private fun handleIncomingJson(raw: String, config: SetupConfig, cleanModel: String, isBinary: Boolean) {
        runCatching {
            val root = json.parseToJsonElement(raw).jsonObject

            // 1. Handle explicit JSON error payloads from server
            root["error"]?.jsonObject?.let { err ->
                val errCode = err["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: 400
                val errMsg = err["message"]?.jsonPrimitive?.content ?: err.toString()
                logger.error("GeminiLive", "[SERVER_ERROR] binary=$isBinary code=$errCode msg=$errMsg")
                if (!setupConfirmed.get() && (errCode == 400 || errMsg.contains("not supported", ignoreCase = true))) {
                    val reduced = currentOptions.stepDown(errMsg)
                    if (reduced != null) {
                        logger.warn("GeminiLive", "[SETUP_STEPDOWN_JSON] ${currentOptions.summary()} -> ${reduced.summary()}")
                        openSocket(config, reduced)
                        return
                    }
                }
                emitError("Server error ($errCode): $errMsg", errCode)
                return
            }

            // 2. Setup acknowledgment — nothing is streamed before this arrives
            if (root.containsKey("setupComplete")) {
                setupTimeoutJob?.cancel()
                val latency = (System.currentTimeMillis() - socketOpenedAtMs).coerceAtLeast(1L)
                setupConfirmed.set(true)
                reconnectAttempts.set(0)
                cachedModelOptions[cleanModel] = currentOptions
                _state.value = LiveSessionState.SetupComplete
                _turnPhase.value = LiveTurnPhase.LISTENING
                _diagnostics.value = _diagnostics.value.copy(
                    connectionState = "Connected",
                    turnPhase = LiveTurnPhase.LISTENING,
                    setupConfirmed = true,
                    setupLatencyMs = latency,
                    lastError = ""
                )
                logger.info("GeminiLive", "[SETUP_COMPLETE] model=$cleanModel latency=${latency}ms binary=$isBinary opts=${currentOptions.summary()}")

                val trigger = pendingHiddenTrigger ?: config.initialHiddenTrigger
                if (!trigger.isNullOrBlank()) {
                    pendingHiddenTrigger = null
                    lastConfig = config.copy(initialHiddenTrigger = null)
                    sendClientContentTurn(trigger)
                }
            }

            // 3. GoAway proactive graceful reconnect
            root["goAway"]?.jsonObject?.let { goAway ->
                val timeLeft = goAway["timeLeft"]?.jsonPrimitive?.content ?: "soon"
                logger.warn("GeminiLive", "[GO_AWAY] timeLeft=$timeLeft; scheduling graceful reconnect")
                if (!intentionalClose) {
                    scope.launch {
                        delay(300)
                        if (!intentionalClose) {
                            openSocket(config, currentOptions)
                        }
                    }
                }
            }

            // 4. Session resumption token updates
            root["sessionResumptionUpdate"]?.jsonObject?.let { upd ->
                val resumable = upd["resumable"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                val handle = upd["newHandle"]?.jsonPrimitive?.content
                if (resumable && !handle.isNullOrBlank()) {
                    resumptionHandle = handle
                    logger.info("GeminiLive", "[RESUMPTION_HANDLE] Updated")
                }
            }

            // 5. Server content: transcripts, audio chunks, barge-in, turnComplete
            root["serverContent"]?.jsonObject?.let { content ->
                val interrupted = content["interrupted"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                if (interrupted) {
                    logger.info("GeminiLive", "[INTERRUPTED] Barge-in detected; flushing output track")
                    _bargeInEvent.tryEmit(Unit)
                    _turnPhase.value = LiveTurnPhase.LISTENING
                    _diagnostics.value = _diagnostics.value.copy(turnPhase = LiveTurnPhase.LISTENING)
                }

                val inText = content["inputTranscription"]?.jsonObject?.get("text")?.jsonPrimitive?.content
                    ?: content["inputAudioTranscription"]?.jsonObject?.get("text")?.jsonPrimitive?.content
                if (!inText.isNullOrBlank()) {
                    logger.info("GeminiLive", "[INPUT_TRANSCRIPT] ${inText.take(80)}")
                    appendCaption("User", inText, mergeRecent = true)
                    _turnPhase.value = LiveTurnPhase.THINKING
                }

                val outText = content["outputTranscription"]?.jsonObject?.get("text")?.jsonPrimitive?.content
                    ?: content["outputAudioTranscription"]?.jsonObject?.get("text")?.jsonPrimitive?.content
                if (!outText.isNullOrBlank()) {
                    lastTurnHadOutputTranscription = true
                    appendCaption("Ringo", outText, mergeRecent = true)
                }

                content["modelTurn"]?.jsonObject?.get("parts")?.jsonArray?.forEach { partEl ->
                    val part = partEl as? JsonObject ?: return@forEach
                    val isThought = part["thought"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                    if (!isThought) {
                        part["text"]?.jsonPrimitive?.content?.let { txt ->
                            if (txt.isNotBlank() && !lastTurnHadOutputTranscription) {
                                appendCaption("Ringo", txt, mergeRecent = true)
                            }
                        }
                    }
                    part["inlineData"]?.jsonObject?.let { inline ->
                        val mime = inline["mimeType"]?.jsonPrimitive?.content.orEmpty()
                        val b64 = inline["data"]?.jsonPrimitive?.content.orEmpty()
                        if (mime.lowercase().startsWith("audio/") && b64.isNotEmpty()) {
                            val pcm = Base64.decode(b64, Base64.DEFAULT)
                            val rate = SAMPLE_RATE_REGEX.find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24_000
                            if (pcm.isNotEmpty()) {
                                audioOutChannel.trySend(PcmAudioChunk(pcm, rate))
                                _turnPhase.value = LiveTurnPhase.SPEAKING
                                val prev = _diagnostics.value
                                _diagnostics.value = prev.copy(
                                    turnPhase = LiveTurnPhase.SPEAKING,
                                    audioChunksReceived = prev.audioChunksReceived + 1,
                                    audioBytesReceived = prev.audioBytesReceived + pcm.size
                                )
                            }
                        }
                    }
                }

                val turnComplete = content["turnComplete"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                val genComplete = content["generationComplete"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                if (turnComplete || genComplete) {
                    lastTurnHadOutputTranscription = false
                    _turnPhase.value = LiveTurnPhase.LISTENING
                    _diagnostics.value = _diagnostics.value.copy(turnPhase = LiveTurnPhase.LISTENING)
                    logger.info("GeminiLive", "[TURN_COMPLETE] turn=$turnComplete gen=$genComplete")
                }
            }

            // 6. Live tool calls
            root["toolCall"]?.jsonObject?.get("functionCalls")?.jsonArray?.forEach { callEl ->
                val callObj = callEl.jsonObject
                val id = callObj["id"]?.jsonPrimitive?.content ?: ""
                val name = callObj["name"]?.jsonPrimitive?.content ?: ""
                val args = callObj["args"]?.toString() ?: "{}"
                if (name.isNotBlank()) {
                    logger.info("GeminiLive", "[TOOL_CALL] $name")
                    _toolCalls.tryEmit(LiveToolCall(id, name, args))
                }
            }
        }.onFailure { ex ->
            logger.error("GeminiLive", "[PARSE_ERROR] ${ex.message}; raw=${raw.take(160)}")
        }
    }

    private fun appendCaption(speaker: String, chunk: String, mergeRecent: Boolean) {
        val list = _captions.value.toMutableList()
        val last = list.lastOrNull()
        val now = System.currentTimeMillis()
        if (mergeRecent && last != null && last.speaker == speaker && now - last.timestampEpochMs < 6000) {
            val separator = if (last.text.endsWith(" ") || chunk.startsWith(" ") || chunk.startsWith(",") || chunk.startsWith(".") || chunk.startsWith("!") || chunk.startsWith("?")) "" else " "
            val merged = (last.text + separator + chunk).replace(Regex(" {2,}"), " ").trim()
            list[list.lastIndex] = last.copy(text = merged, timestampEpochMs = now)
        } else {
            list.add(CaptionLine(speaker, chunk.trim(), now))
        }
        _captions.value = list.takeLast(120)
    }

    /**
     * Real WebSocket handshake probe for a specific live model.
     * Tests `setup` -> `setupComplete`, stepping down optional fields if rejected with 1007/error,
     * and returns whether the model is compatible and which setup profile works.
     */
    suspend fun probeModelCompatibility(
        apiKey: String,
        modelId: String,
        voiceName: String
    ): LiveModelCompatibility {
        val cleanModel = modelId.removePrefix("models/")
        var options = LiveSetupOptions()
        var attempt = 0
        while (attempt < 5) {
            attempt++
            val result = runSingleProbe(apiKey.trim(), cleanModel, voiceName, options)
            if (result.compatible) {
                cachedModelOptions[cleanModel] = options
                return LiveModelCompatibility(
                    modelId = cleanModel,
                    compatible = true,
                    reason = result.reason,
                    workingOptions = options,
                    latencyMs = result.latencyMs
                )
            }
            if (result.retryableWithStepDown) {
                val next = options.stepDown(result.reason)
                if (next != null) {
                    options = next
                    continue
                }
            }
            return LiveModelCompatibility(
                modelId = cleanModel,
                compatible = false,
                reason = result.reason,
                workingOptions = options,
                latencyMs = result.latencyMs
            )
        }
        return LiveModelCompatibility(cleanModel, false, "Compatibility probe exhausted options")
    }

    private data class ProbeStepResult(
        val compatible: Boolean,
        val reason: String,
        val retryableWithStepDown: Boolean,
        val latencyMs: Long
    )

    private suspend fun runSingleProbe(
        apiKey: String,
        cleanModel: String,
        voiceName: String,
        options: LiveSetupOptions
    ): ProbeStepResult {
        val deferred = CompletableDeferred<ProbeStepResult>()
        val started = System.currentTimeMillis()
        val req = Request.Builder().url("$wsUrl?key=$apiKey").build()
        val dummyConfig = SetupConfig(apiKey, cleanModel, voiceName, "You are Ringo.")
        val ws = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(buildSetupJson(dummyConfig, cleanModel, null, options))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleProbeMsg(webSocket, text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleProbeMsg(webSocket, bytes.utf8())
            }

            private fun handleProbeMsg(ws: WebSocket, payload: String) {
                val root = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return
                if (root.containsKey("setupComplete")) {
                    val lat = System.currentTimeMillis() - started
                    ws.close(1000, "Probe OK")
                    deferred.complete(ProbeStepResult(true, "Verified (${options.summary()})", false, lat))
                } else {
                    root["error"]?.jsonObject?.let { err ->
                        val code = err["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: 400
                        val msg = err["message"]?.jsonPrimitive?.content ?: "Setup error"
                        ws.close(1000, "Probe error")
                        deferred.complete(
                            ProbeStepResult(
                                compatible = false,
                                reason = "HTTP $code: $msg",
                                retryableWithStepDown = (code == 400),
                                latencyMs = System.currentTimeMillis() - started
                            )
                        )
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code ?: 0
                val msg = t.message ?: "Connection failed"
                deferred.complete(
                    ProbeStepResult(false, if (code > 0) "HTTP $code: $msg" else msg, false, System.currentTimeMillis() - started)
                )
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!deferred.isCompleted) {
                    deferred.complete(
                        ProbeStepResult(
                            compatible = false,
                            reason = "WS $code: ${reason.ifBlank { "Closed before setupComplete" }}",
                            retryableWithStepDown = (code == 1007 || code == 1003),
                            latencyMs = System.currentTimeMillis() - started
                        )
                    )
                }
            }
        })

        val res = withTimeoutOrNull(8_000L) { deferred.await() }
        if (res == null) {
            ws.cancel()
            return ProbeStepResult(false, "Timed out waiting for setupComplete", false, 8_000L)
        }
        return res
    }

    private fun buildSetupJson(
        config: SetupConfig,
        cleanModel: String,
        handle: String?,
        options: LiveSetupOptions
    ): String {
        return buildJsonObject {
            put("setup", buildJsonObject {
                put("model", "models/$cleanModel")
                put("generationConfig", buildJsonObject {
                    put("responseModalities", buildJsonArray { add(JsonPrimitive("AUDIO")) })
                    if (options.includeSpeechConfig) {
                        put("speechConfig", buildJsonObject {
                            put("voiceConfig", buildJsonObject {
                                put("prebuiltVoiceConfig", buildJsonObject {
                                    put("voiceName", config.voiceName)
                                })
                            })
                        })
                    }
                })
                if (options.includeSystemInstruction && config.systemInstruction.isNotBlank()) {
                    put("systemInstruction", buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", config.systemInstruction) })
                        })
                    })
                }
                if (options.includeInputTranscription) {
                    put("inputAudioTranscription", buildJsonObject {})
                }
                if (options.includeOutputTranscription) {
                    put("outputAudioTranscription", buildJsonObject {})
                }
                if (options.includeContextCompression) {
                    put("contextWindowCompression", buildJsonObject {
                        put("slidingWindow", buildJsonObject {})
                    })
                }
                if (options.includeSessionResumption) {
                    if (!handle.isNullOrBlank()) {
                        put("sessionResumption", buildJsonObject { put("handle", handle) })
                    } else {
                        put("sessionResumption", buildJsonObject {})
                    }
                }
                if (options.includeTools) {
                    put("tools", buildJsonArray {
                        add(buildJsonObject {
                            put("functionDeclarations", buildJsonArray {
                                add(buildFunctionDecl(
                                    "schedule_followup_call",
                                    "Schedule a follow-up call or reminder call for the user",
                                    mapOf(
                                        "title" to "Short call title",
                                        "delay_minutes" to "Minutes from now to call (integer)",
                                        "goal" to "What Ringo should discuss"
                                    )
                                ))
                                add(buildFunctionDecl(
                                    "save_task_item",
                                    "Save a todo, shopping item, note, habit, expense, or reminder",
                                    mapOf(
                                        "category" to "todo|shopping|note|habit|expense|lending|bill|medicine",
                                        "title" to "Item title",
                                        "details" to "Extra details or amount"
                                    )
                                ))
                                add(buildFunctionDecl(
                                    "save_memory_fact",
                                    "Remember a non-sensitive user preference or routine",
                                    mapOf(
                                        "category" to "preference|routine|fact",
                                        "key" to "Short fact key",
                                        "value" to "Fact value"
                                    )
                                ))
                            })
                        })
                    })
                }
            })
        }.toString()
    }

    private fun buildFunctionDecl(name: String, desc: String, params: Map<String, String>) = buildJsonObject {
        put("name", name)
        put("description", desc)
        put("parameters", buildJsonObject {
            put("type", "OBJECT")
            put("properties", buildJsonObject {
                params.forEach { (k, d) ->
                    put(k, buildJsonObject {
                        put("type", "STRING")
                        put("description", d)
                    })
                }
            })
        })
    }
}
