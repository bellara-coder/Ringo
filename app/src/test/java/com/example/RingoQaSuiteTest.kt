package com.example

import android.app.AlarmManager
import android.content.Context
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ringo.ai.GeminiLiveClient
import com.example.ringo.ai.GeminiRestClient
import com.example.ringo.ai.LiveSessionState
import com.example.ringo.ai.LiveTurnPhase
import com.example.ringo.ai.NaturalTimeParser
import com.example.ringo.ai.PlanCreationOutcome
import com.example.ringo.ai.PlanEngine
import com.example.ringo.ai.PricingRepository
import com.example.ringo.ai.TimeParseResult
import com.example.ringo.ai.TtsAudioManager
import com.example.ringo.call.CallScheduler
import com.example.ringo.core.backup.BackupManager
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import com.example.ringo.core.i18n.AppLanguage
import com.example.ringo.core.i18n.AppStrings
import com.example.ringo.core.security.KeystoreCrypto
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.RingoDatabase
import com.example.ringo.data.db.TaskItemEntity
import com.example.ringo.data.prefs.UserPreferencesRepository
import com.example.ringo.data.repo.RingoRepository
import com.example.ringo.tasks.SystemTaskExecutor
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.wakeword.WakePhraseMatcher
import com.example.ringo.wakeword.WakeWordEngine
import com.example.ui.theme.RingoTheme
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RingoQaSuiteTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun qaRound1_keysModelsFailoverAndPricing() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, RingoDatabase::class.java).allowMainThreadQueries().build()
        val prefs = UserPreferencesRepository(context)
        val crypto = KeystoreCrypto(context)
        val repo = RingoRepository(db, prefs, crypto)
        val logger = DiagnosticsLogger(db.diagnosticLogDao()) { runBlocking { repo.getAllPlaintextKeysForScrubbing() } }

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var failoverTriggered = false
        val baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"

        server.createContext("/v1beta/models") { exchange ->
            val query = exchange.requestURI.query.orEmpty()
            val (code, body) = when {
                query.contains("key=BAD_KEY_1234") -> {
                    401 to """{"error":{"message":"API key not valid"}}"""
                }
                query.contains("key=QUOTA_KEY_1111") -> {
                    429 to """{"error":{"message":"Quota exceeded"}}"""
                }
                query.contains("pageToken=page2") -> {
                    200 to """{
                      "models": [
                        {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","supportedGenerationMethods":["generateContent"]}
                      ]
                    }"""
                }
                else -> {
                    200 to """{
                      "models": [
                        {"name":"models/gemini-3.8-live","displayName":"Gemini 3.8 Live","supportedGenerationMethods":["bidiGenerateContent","generateContent"]}
                      ],
                      "nextPageToken": "page2"
                    }"""
                }
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            val rest = GeminiRestClient(
                repo = repo,
                logger = logger,
                onFailoverNotify = { failoverTriggered = true },
                baseUrl = baseUrl
            )

            val badResult = rest.testApiKey("BAD_KEY_1234")
            assertFalse(badResult.valid)
            assertEquals(401, badResult.httpCode)

            repo.addApiKey("Primary", "QUOTA_KEY_1111")
            repo.addApiKey("Backup 1", "GOOD_KEY_9999")
            val savedKeys = db.apiKeyDao().getAll()
            assertEquals(2, savedKeys.size)
            assertEquals("1111", savedKeys[0].last4)
            assertEquals("9999", savedKeys[1].last4)
            assertFalse(savedKeys[0].encryptedKey.contains("QUOTA_KEY"))

            val modelsRes = rest.fetchModelsWithFailover()
            assertTrue("Expected failover to succeed", modelsRes.isSuccess)
            assertTrue("Expected failover callback", failoverTriggered)
            assertEquals(1, rest.liveModels.value.size)
            assertEquals("gemini-3.8-live", rest.liveModels.value.first().shortId)
            assertEquals(2, rest.plannerModels.value.size)

            val scrubbed = KeystoreCrypto.scrubSecrets("Error calling ?key=GOOD_KEY_9999", listOf("GOOD_KEY_9999"))
            assertFalse(scrubbed.contains("GOOD_KEY_9999"))

            val pricingRepo = PricingRepository(context)
            assertEquals("Free & Paid", pricingRepo.resolvePricing("gemini-3.8-live", "").badge)
            assertEquals("Unknown", pricingRepo.resolvePricing("gemini-unmapped-model-xyz", "").badge)
        } finally {
            server.stop(0)
            db.close()
        }
    }

    @Test
    fun qaRound1_liveWebSocketProtocolBinaryAndAdaptiveStepDown() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, RingoDatabase::class.java).allowMainThreadQueries().build()
        val logger = DiagnosticsLogger(db.diagnosticLogDao())
        val receivedFrames = CopyOnWriteArrayList<String>()
        val connectionAttempt = AtomicInteger(0)

        val expectedPcm = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x55, 0x66)
        val b64Pcm = Base64.encodeToString(expectedPcm, Base64.NO_WRAP)

        val serverSocket = ServerSocket(0, 10, InetSocketAddress("127.0.0.1", 0).address)
        val wsThread = thread(isDaemon = true) {
            while (!serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    client.use { sock ->
                        val input = BufferedInputStream(sock.getInputStream())
                        val output = sock.getOutputStream()
                        val reqLineAndHeaders = readHttpHeaders(input)
                        val keyLine = reqLineAndHeaders.lines().firstOrNull {
                            it.startsWith("Sec-WebSocket-Key:", ignoreCase = true)
                        } ?: return@thread
                        val wsKey = keyLine.substringAfter(":").trim()
                        val accept = java.util.Base64.getEncoder().encodeToString(
                            MessageDigest.getInstance("SHA-1")
                                .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray())
                        )
                        val handshakeResp = "HTTP/1.1 101 Switching Protocols\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: $accept\r\n\r\n"
                        output.write(handshakeResp.toByteArray())
                        output.flush()

                        val attempt = connectionAttempt.incrementAndGet()
                        val firstFrame = readWsFrameText(input) ?: return@thread
                        receivedFrames.add("ATTEMPT_$attempt:$firstFrame")

                        if (firstFrame.contains("bad-404-model")) {
                            // Hard error payload for probe test
                            writeWsFrame(
                                output,
                                opcode = 0x1,
                                payload = """{"error":{"code":404,"message":"Model not found"}}""".toByteArray()
                            )
                            writeWsClose(output, 1000, "Done")
                            return@thread
                        }

                        if (attempt == 1 && firstFrame.contains("\"tools\"")) {
                            // Reject attempt 1 because of unsupported tools option -> forces adaptive stepDown
                            writeWsClose(output, 1007, "Invalid tools configuration for model")
                            return@thread
                        }

                        // Send setupComplete as BINARY frame (0x82) to prove ByteString handler works!
                        writeWsFrame(output, opcode = 0x2, payload = """{"setupComplete":{}}""".toByteArray())

                        // Read clientContent hidden greeting trigger (if connect() session)
                        sock.soTimeout = 1200
                        val nextFrame = runCatching { readWsFrameText(input) }.getOrNull()
                        if (nextFrame != null) {
                            receivedFrames.add("POST_SETUP:$nextFrame")
                            // Reply with binary PCM audio + outputTranscription + inputTranscription + sessionResumptionUpdate + turnComplete
                            writeWsFrame(
                                output,
                                opcode = 0x2,
                                payload = ("""{"sessionResumptionUpdate":{"resumable":true,"newHandle":"resume-tok-42"},""" +
                                    """"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"$b64Pcm"}}]},""" +
                                    """"outputTranscription":{"text":"Hi, I'm Ringo!"},""" +
                                    """"inputTranscription":{"text":"Hello Ringo"},""" +
                                    """"turnComplete":true}}""").toByteArray()
                            )
                        }
                        Thread.sleep(250)
                        writeWsClose(output, 1000, "Normal end")
                    }
                }
            }
        }

        try {
            val liveClient = GeminiLiveClient(
                logger = logger,
                wsUrl = "ws://127.0.0.1:${serverSocket.localPort}/ws"
            )

            // Collect first emitted PCM audio chunk asynchronously
            val audioDeferred = async {
                withTimeout(8_000L) { liveClient.audioOutFlow.take(1).toList().first() }
            }

            // Sending mic PCM BEFORE setupComplete must be safely gated (not transmitted)
            liveClient.sendPcmAudio(byteArrayOf(1, 2, 3, 4))

            liveClient.connect(
                GeminiLiveClient.SetupConfig(
                    apiKey = "TEST_WS_KEY",
                    modelId = "gemini-3.8-live",
                    voiceName = "Aoede",
                    systemInstruction = "Speak Malayalam & English.",
                    initialHiddenTrigger = "Greet as Ringo and run the call."
                )
            )

            val pcmChunk = audioDeferred.await()
            assertEquals(24_000, pcmChunk.sampleRateHz)
            assertArrayEquals(expectedPcm, pcmChunk.pcmBytes)

            // Wait briefly for turnComplete + captions state update
            withTimeout(4_000L) {
                while (liveClient.captions.value.size < 2) {
                    kotlinx.coroutines.delay(40)
                }
            }

            assertTrue("Expected adaptive 1007 stepDown reconnect", connectionAttempt.get() >= 2)
            assertTrue(receivedFrames.first().contains("\"model\":\"models/gemini-3.8-live\""))
            assertTrue(receivedFrames.any { it.startsWith("POST_SETUP:") && it.contains("\"clientContent\"") })
            assertTrue(liveClient.captions.value.any { it.speaker == "Ringo" && it.text.contains("Hi, I'm Ringo!") })
            assertTrue(liveClient.captions.value.any { it.speaker == "User" && it.text.contains("Hello Ringo") })
            assertFalse(liveClient.captions.value.any { it.text.contains("Greet as Ringo") })
            assertTrue(
                liveClient.turnPhase.value == LiveTurnPhase.LISTENING ||
                    liveClient.turnPhase.value == LiveTurnPhase.IDLE
            )
            liveClient.disconnect()

            // Verify compatibility probe on compatible vs incompatible models
            val compatOk = liveClient.probeModelCompatibility("TEST_WS_KEY", "gemini-3.8-live", "Aoede")
            assertTrue("Expected compatible probe result", compatOk.compatible)

            val compatBad = liveClient.probeModelCompatibility("TEST_WS_KEY", "bad-404-model", "Aoede")
            assertFalse("Expected failing 404 model marked Not compatible", compatBad.compatible)
            assertTrue(compatBad.reason.contains("404"))
        } finally {
            serverSocket.close()
            wsThread.join(500)
            db.close()
        }
    }

    @Test
    fun qaRound1_ttsAudioCacheGenerationAndCleanup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, RingoDatabase::class.java).allowMainThreadQueries().build()
        val prefs = UserPreferencesRepository(context)
        val crypto = KeystoreCrypto(context)
        val repo = RingoRepository(db, prefs, crypto)
        val logger = DiagnosticsLogger(db.diagnosticLogDao())

        val fakePcm = ByteArray(4800) { idx -> (idx % 127).toByte() } // 100ms of 24kHz mono PCM
        val b64Pcm = Base64.encodeToString(fakePcm, Base64.NO_WRAP)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/") { exchange ->
            val path = exchange.requestURI.path
            val body = if (path.endsWith("/models")) {
                """{"models":[{"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}]}"""
            } else {
                """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;rate=24000","data":"$b64Pcm"}}]}}]}"""
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            repo.addApiKey("Primary", "TTS_TEST_KEY_4321")
            val rest = GeminiRestClient(repo, logger, baseUrl = "http://127.0.0.1:${server.address.port}/v1beta")
            rest.fetchModelsWithFailover()
            val tts = TtsAudioManager(context, rest, logger)

            val greetingFile = tts.ensureGreetingClip("Aoede")
            assertNotNull("Expected cached greeting WAV file", greetingFile)
            assertTrue(tts.verifyWavReadable(greetingFile!!))

            val planAudioRes = tts.generatePlanAudioOrQueueRetry(99L, "Time for your medicine!", "Aoede")
            assertTrue("Expected plan TTS audio generation to succeed", planAudioRes.isSuccess)
            val planFile = planAudioRes.getOrThrow()
            assertTrue(tts.verifyWavReadable(planFile))

            tts.deletePlanAudio(99L)
            assertFalse("Deleted plan audio must be removed from disk", planFile.exists())
        } finally {
            server.stop(0)
            db.close()
        }
    }

    @Test
    fun qaRound1_naturalTimeAdaptivePlanWakeWordAndBackup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, RingoDatabase::class.java).allowMainThreadQueries().build()
        val prefs = UserPreferencesRepository(context)
        val crypto = KeystoreCrypto(context)
        val repo = RingoRepository(db, prefs, crypto)
        val logger = DiagnosticsLogger(db.diagnosticLogDao())
        val rest = GeminiRestClient(repo, logger)
        val executor = SystemTaskExecutor(context)
        val planEngine = PlanEngine(repo, rest, executor, ttsAudioManager = null, logger = logger)
        val scheduler = CallScheduler(context, repo, logger)

        assertTrue(NaturalTimeParser.parse("Call me tomorrow 2 pm about the meeting") is TimeParseResult.Resolved)
        assertTrue(NaturalTimeParser.parse("after half an hour") is TimeParseResult.Resolved)
        assertTrue(NaturalTimeParser.parse("every day at 8") is TimeParseResult.Resolved)
        assertTrue(NaturalTimeParser.parse("നാളെ 2 മണിക്ക് വിളിക്കൂ") is TimeParseResult.Resolved)
        assertTrue(NaturalTimeParser.parse("അര മണിക്കൂർ കഴിഞ്ഞ്") is TimeParseResult.Resolved)
        assertTrue(NaturalTimeParser.parse("remind me") is TimeParseResult.NeedsClarification)

        val outcome = planEngine.createPlanFromUserRequest("Call me tomorrow 2 pm about meeting")
        assertTrue(outcome is PlanCreationOutcome.Created)
        val created = (outcome as PlanCreationOutcome.Created).plans.first()
        assertTrue(created.fallbackScript.isNotBlank())

        val pastPlanId = db.callPlanDao().insert(
            CallPlanEntity(
                title = "Missed While Powered Off",
                goal = "Check meds",
                language = "Malayalam",
                scheduledAtEpochMs = System.currentTimeMillis() - 600_000L,
                status = "SCHEDULED",
                planJson = "{}",
                fallbackScript = "Fallback"
            )
        )
        scheduler.schedulePlan(created)
        val alarmShadow = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        assertTrue("Expected scheduled alarm", alarmShadow.scheduledAlarms.isNotEmpty())

        val missedCount = scheduler.restoreAllAfterBootOrTimeChange()
        assertEquals(1, missedCount)
        assertEquals("MISSED", db.callPlanDao().getById(pastPlanId)?.status)
        assertTrue(db.callHistoryDao().getAll().any { it.outcome == "MISSED" })

        assertTrue(WakePhraseMatcher.scoreMatch("hey ringo", "Hey Ringo", 0.65f).matched)
        assertTrue(WakePhraseMatcher.scoreMatch("hey ringu", "Hey Ringo", 0.65f).matched)
        assertTrue(WakePhraseMatcher.scoreMatch("hey lingo", "Hey Ringo", 0.65f).matched)
        assertTrue(WakePhraseMatcher.scoreMatch("ey ringo", "Hey Ringo", 0.65f).matched)
        assertTrue(WakePhraseMatcher.scoreMatch("hi ringo", "Hey Ringo", 0.65f).matched)
        assertFalse(WakePhraseMatcher.scoreMatch("open calculator", "Hey Ringo", 0.65f).matched)

        val wakeEngine = WakeWordEngine(context, repo)
        val sampleA = listOf(listOf(0.5f, 0.2f, 0.1f), listOf(0.6f, 0.3f, 0.1f))
        assertEquals(0f, wakeEngine.computeDtwDistance(sampleA, sampleA), 0.001f)

        repo.saveMemoryFact("fact", "My UPI PIN", "1234")
        repo.saveMemoryFact("preference", "Morning Tea", "Black tea without sugar")
        val memories = db.memoryFactDao().getAll()
        assertEquals(1, memories.size)
        assertEquals("Morning Tea", memories.first().factKey)

        repo.saveTask(TaskItemEntity(category = "todo", title = "Buy milk"))
        val encrypted = repo.exportEncryptedBackup("secretPass123")
        assertFalse(encrypted.contains("Buy milk"))
        val restoredPayload = BackupManager.decryptPayload(encrypted, "secretPass123")
        assertFalse(restoredPayload.keysIncluded)
        assertTrue(restoredPayload.tasks.any { it.title == "Buy milk" })

        db.close()
    }

    @Test
    fun qaRound1_uiRedesignNavigationVoiceTestAndMalayalam() {
        val app = ApplicationProvider.getApplicationContext<com.example.ringo.RingoApp>()
        runBlocking { app.container.repo.prefs.update { com.example.ringo.data.prefs.UserPrefs() } }
        val vm = RingoViewModel(app)

        composeRule.setContent {
            val prefs = vm.prefs.collectAsStateWithLifecycle().value
            RingoTheme(themePreference = prefs.themePreference, appLanguage = prefs.uiLanguage) {
                RingoRootApp(vm = vm, onboardingCompleted = prefs.onboardingCompleted, showSplash = false)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Meet Ringo").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_next_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connect Gemini API").assertIsDisplayed()

        // Complete onboarding in English and verify Home screen + plan input + bottom nav
        runBlocking {
            app.container.repo.prefs.update { it.copy(uiLanguage = AppLanguage.ENGLISH, onboardingCompleted = true) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_talk_live_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_talk_center_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("home_list").performScrollToNode(hasTestTag("home_plan_submit_btn"))
        composeRule.onNodeWithTag("home_plan_input").performTextInput("Call me tomorrow 2 pm")
        composeRule.onNodeWithTag("home_plan_submit_btn").performClick()
        composeRule.waitForIdle()

        // Navigate across Tasks, History, Settings -> Voice Test Diagnostics
        composeRule.onNodeWithText("Tasks").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tasks_search_input").assertIsDisplayed()

        composeRule.onNodeWithText("History").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Call History").fetchSemanticsNodes().isNotEmpty())

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_voice_test_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_voice_test_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_test_run_btn").assertIsDisplayed()

        // Navigate back from VoiceTest -> Settings -> Home and switch languages (Malayalam -> Hindi -> English)
        composeRule.onNodeWithContentDescription(AppStrings.English.backBtn).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Home").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_list").performScrollToIndex(0)
        composeRule.waitForIdle()

        runBlocking {
            app.container.repo.prefs.update { it.copy(uiLanguage = AppLanguage.MALAYALAM) }
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("റിംഗോ", substring = true).fetchSemanticsNodes().isNotEmpty())

        runBlocking {
            app.container.repo.prefs.update { it.copy(uiLanguage = AppLanguage.HINDI) }
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("रिंगो", substring = true).fetchSemanticsNodes().isNotEmpty())

        runBlocking {
            app.container.repo.prefs.update { it.copy(uiLanguage = AppLanguage.ENGLISH) }
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Ringo", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun qaRound2_closeAndReopenPersistenceAndMigration() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("ringo_database.db")

        // Session 1: Save encrypted key, call schedule with cachedAudioPath/audioStatus, task, memory, and Malayalam pref
        val db1 = Room.databaseBuilder(context, RingoDatabase::class.java, "ringo_database.db")
            .addMigrations(RingoDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val prefs1 = UserPreferencesRepository(context)
        val crypto1 = KeystoreCrypto(context)
        val repo1 = RingoRepository(db1, prefs1, crypto1)

        repo1.addApiKey("Primary", "PERSISTED_KEY_7788")
        val planId = db1.callPlanDao().insert(
            CallPlanEntity(
                title = "Persisted Dentist Call",
                goal = "Remind about appointment",
                language = "Malayalam",
                scheduledAtEpochMs = System.currentTimeMillis() + 3_600_000L,
                status = "SCHEDULED",
                planJson = """{"title":"Persisted Dentist Call"}""",
                fallbackScript = "Dentist reminder",
                cachedAudioPath = "/tmp/plan_test.wav",
                audioStatus = "READY"
            )
        )
        repo1.saveTask(TaskItemEntity(category = "shopping", title = "Coconut oil"))
        repo1.saveMemoryFact("routine", "Wakeup", "6:30 AM")
        prefs1.update {
            it.copy(
                uiLanguage = AppLanguage.MALAYALAM,
                selectedLiveModel = "gemini-3.8-live",
                snoozeMinutes = 15,
                onboardingCompleted = true
            )
        }
        db1.close()

        // Session 2: Simulate complete app kill & reopen on the SAME persistent storage without reset
        val db2 = Room.databaseBuilder(context, RingoDatabase::class.java, "ringo_database.db")
            .addMigrations(RingoDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val prefs2 = UserPreferencesRepository(context)
        val crypto2 = KeystoreCrypto(context)
        val repo2 = RingoRepository(db2, prefs2, crypto2)
        val logger2 = DiagnosticsLogger(db2.diagnosticLogDao())
        val scheduler2 = CallScheduler(context, repo2, logger2)

        val keysAfterReopen = db2.apiKeyDao().getAll()
        assertEquals(1, keysAfterReopen.size)
        assertEquals("7788", keysAfterReopen.first().last4)
        assertEquals("PERSISTED_KEY_7788", repo2.decryptKey(keysAfterReopen.first()))

        val planAfterReopen = db2.callPlanDao().getById(planId)
        assertNotNull(planAfterReopen)
        assertEquals("Persisted Dentist Call", planAfterReopen?.title)
        assertEquals("/tmp/plan_test.wav", planAfterReopen?.cachedAudioPath)
        assertEquals("READY", planAfterReopen?.audioStatus)

        scheduler2.restoreAllAfterBootOrTimeChange()
        val alarmShadow = Shadows.shadowOf(context.getSystemService(AlarmManager::class.java))
        assertTrue("Restored alarm must exist after reopen", alarmShadow.scheduledAlarms.isNotEmpty())

        assertTrue(db2.taskItemDao().getAll().any { it.title == "Coconut oil" })
        assertTrue(db2.memoryFactDao().getAll().any { it.factKey == "Wakeup" && it.factValue == "6:30 AM" })

        val reopenedPrefs = prefs2.prefsFlow.first()
        assertEquals(AppLanguage.MALAYALAM, reopenedPrefs.uiLanguage)
        assertEquals("gemini-3.8-live", reopenedPrefs.selectedLiveModel)
        assertEquals(15, reopenedPrefs.snoozeMinutes)
        assertTrue(reopenedPrefs.onboardingCompleted)

        db2.close()
    }

    // --- Minimal pure-JDK RFC-6455 helpers for real OkHttp WebSocket test verification ---

    private fun readHttpHeaders(input: InputStream): String {
        val buf = ByteArrayOutputStream()
        var prev4 = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            buf.write(b)
            prev4 = ((prev4 shl 8) or (b and 0xFF))
            if (prev4 == 0x0D0A0D0A) break
        }
        return buf.toString(Charsets.UTF_8.name())
    }

    private fun readWsFrameText(input: InputStream): String? {
        val b1 = input.read()
        val b2 = input.read()
        if (b1 < 0 || b2 < 0) return null
        val opcode = b1 and 0x0F
        if (opcode == 0x8) return null // Close frame
        val masked = (b2 and 0x80) != 0
        var len = (b2 and 0x7F).toLong()
        if (len == 126L) {
            val hi = input.read()
            val lo = input.read()
            len = ((hi shl 8) or lo).toLong()
        } else if (len == 127L) {
            var v = 0L
            repeat(8) { v = (v shl 8) or (input.read().toLong() and 0xFF) }
            len = v
        }
        val mask = if (masked) ByteArray(4) { input.read().toByte() } else null
        val data = ByteArray(len.toInt())
        var off = 0
        while (off < data.size) {
            val r = input.read(data, off, data.size - off)
            if (r < 0) break
            off += r
        }
        if (mask != null) {
            for (i in data.indices) {
                data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return String(data, Charsets.UTF_8)
    }

    private fun writeWsFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        output.write(0x80 or (opcode and 0x0F))
        when {
            payload.size <= 125 -> output.write(payload.size)
            payload.size <= 65535 -> {
                output.write(126)
                output.write((payload.size ushr 8) and 0xFF)
                output.write(payload.size and 0xFF)
            }
            else -> {
                output.write(127)
                val len = payload.size.toLong()
                for (shift in 56 downTo 0 step 8) {
                    output.write(((len ushr shift) and 0xFF).toInt())
                }
            }
        }
        output.write(payload)
        output.flush()
    }

    private fun writeWsClose(output: OutputStream, code: Int, reason: String) {
        val reasonBytes = reason.toByteArray()
        val payload = ByteArray(2 + reasonBytes.size)
        payload[0] = ((code ushr 8) and 0xFF).toByte()
        payload[1] = (code and 0xFF).toByte()
        System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.size)
        writeWsFrame(output, opcode = 0x8, payload = payload)
        Thread.sleep(60)
    }
}
