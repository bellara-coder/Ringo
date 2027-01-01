package com.example.ringo.tasks

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class InstalledAppInfo(val label: String, val packageName: String)
data class CalendarEventInfo(val id: Long, val title: String, val startMs: Long, val endMs: Long, val location: String)
data class ContactMatch(val name: String, val phone: String?, val email: String?)
data class WebSearchResultItem(val title: String, val snippet: String, val url: String)
data class DeviceStatusSnapshot(val batteryPct: Int, val charging: Boolean, val freeStorageGb: Double, val networkType: String)

/**
 * Executes real Android tasks using ONLY official Android APIs and Intents.
 * Zero AccessibilityService usage. External actions (send, call, delete) open pre-filled
 * system UI or require explicit user confirmation.
 */
class SystemTaskExecutor(private val context: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var torchEnabled = false

    fun setSystemAlarm(hour: Int, minute: Int, label: String): Result<Unit> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun setSystemTimer(seconds: Int, label: String): Result<Unit> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openMapsDirections(destination: String): Result<Unit> = runCatching {
        val encoded = URLEncoder.encode(destination, "UTF-8")
        val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openDialer(phoneNumber: String): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phoneNumber)}")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun draftSms(phoneNumber: String, message: String): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phoneNumber)}")).apply {
            putExtra("sms_body", message)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun draftWhatsApp(phoneNumber: String, message: String): Result<Unit> = runCatching {
        val cleanNum = phoneNumber.replace(Regex("[^0-9+]"), "")
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        val url = if (cleanNum.isNotBlank()) "https://wa.me/$cleanNum?text=$encodedMsg" else "https://wa.me/?text=$encodedMsg"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun draftEmail(to: String, subject: String, body: String): Result<Unit> = runCatching {
        val uri = Uri.parse("mailto:${Uri.encode(to)}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun shareText(text: String, title: String = "Share via"): Result<Unit> = runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, title).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(chooser)
    }

    fun getInstalledLaunchableApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(mainIntent, 0)
        return resolved.map { ri ->
            InstalledAppInfo(
                label = ri.loadLabel(pm).toString(),
                packageName = ri.activityInfo.packageName
            )
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun launchApp(packageName: String): Result<Unit> = runCatching {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: error("App not launchable: $packageName")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
    }

    fun toggleFlashlight(): Result<Boolean> = runCatching {
        val cm = context.getSystemService(CameraManager::class.java)
        val camId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No camera flash available")
        torchEnabled = !torchEnabled
        cm.setTorchMode(camId, torchEnabled)
        torchEnabled
    }

    fun toggleMediaPlayPause(): Result<Unit> = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        am.dispatchMediaKeyEvent(down)
        am.dispatchMediaKeyEvent(up)
    }

    fun adjustVolume(raise: Boolean): Result<Int> = runCatching {
        val am = context.getSystemService(AudioManager::class.java)
        val dir = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        am.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    fun openSystemSettings(page: String): Result<Unit> = runCatching {
        val action = when (page) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "battery" -> Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            "alarm" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM else Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            "notifications" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
            else -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        val intent = Intent(action).apply {
            if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS || action == Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) {
                data = Uri.fromParts("package", context.packageName, null)
            }
            if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    fun openOemAutostartSettings(brand: String): Result<Unit> = runCatching {
        val intents = when (brand.lowercase()) {
            "xiaomi" -> listOf(
                Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            )
            "oppo", "realme" -> listOf(
                Intent().setClassName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                Intent().setClassName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")
            )
            "vivo" -> listOf(
                Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            )
            "samsung" -> listOf(
                Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
            )
            else -> emptyList()
        }
        val launched = intents.any { candidate ->
            runCatching {
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(candidate)
                true
            }.getOrDefault(false)
        }
        if (!launched) {
            openSystemSettings("battery").getOrThrow()
        }
    }

    fun getDeviceStatus(): DeviceStatusSnapshot {
        val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = (stat.availableBlocksLong * stat.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val netType = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            else -> "Connected"
        }
        return DeviceStatusSnapshot(pct, charging, freeGb, netType)
    }

    fun readCalendarEvents(daysAhead: Int = 2): List<CalendarEventInfo> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        }.timeInMillis
        val end = start + daysAhead * 86_400_000L
        val results = mutableListOf<CalendarEventInfo>()
        runCatching {
            val projection = arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.EVENT_LOCATION
            )
            val sel = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? AND ${CalendarContract.Events.DELETED} != 1"
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                sel,
                arrayOf(start.toString(), end.toString()),
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    results.add(
                        CalendarEventInfo(
                            id = c.getLong(0),
                            title = c.getString(1) ?: "Untitled",
                            startMs = c.getLong(2),
                            endMs = c.getLong(3),
                            location = c.getString(4).orEmpty()
                        )
                    )
                }
            }
        }
        return results
    }

    fun readTodaysCalendarSummary(): String {
        val events = readCalendarEvents(1)
        return events.take(6).joinToString("; ") { "${it.title}${if (it.location.isNotBlank()) " @ ${it.location}" else ""}" }
    }

    fun addCalendarEventConfirmed(title: String, startMs: Long, endMs: Long, location: String = ""): Result<Long> = runCatching {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            // Fall back to system calendar insert UI
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                putExtra(CalendarContract.Events.EVENT_LOCATION, location)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            return@runCatching -1L
        }
        var calId = 1L
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.VISIBLE} = 1",
            null,
            null
        )?.use { c ->
            if (c.moveToFirst()) calId = c.getLong(0)
        }
        val cv = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, endMs)
            put(CalendarContract.Events.EVENT_LOCATION, location)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, cv)
        uri?.lastPathSegment?.toLongOrNull() ?: -1L
    }

    fun deleteCalendarEventConfirmed(eventId: Long): Result<Int> = runCatching {
        require(ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            "WRITE_CALENDAR permission required"
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        context.contentResolver.delete(uri, null, null)
    }

    fun searchContacts(query: String): List<ContactMatch> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val matches = mutableListOf<ContactMatch>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { c ->
                while (c.moveToNext() && matches.size < 15) {
                    matches.add(ContactMatch(c.getString(0) ?: "", c.getString(1), null))
                }
            }
        }
        return matches
    }

    @SuppressLint("MissingPermission")
    fun getLastKnownLocation(): Pair<Double, Double>? {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: return null
        return loc.latitude to loc.longitude
    }

    suspend fun fetchQuickWeatherSummary(latOverride: Double? = null, lonOverride: Double? = null): String = withContext(Dispatchers.IO) {
        val coords = if (latOverride != null && lonOverride != null) latOverride to lonOverride else getLastKnownLocation()
        val (lat, lon) = coords ?: (9.9312 to 76.2673) // Kochi default only if location unavailable
        runCatching {
            val req = Request.Builder()
                .url("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,wind_speed_10m,weather_code")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val cur = obj["current"]?.jsonObject ?: return@use ""
                val temp = cur["temperature_2m"]?.jsonPrimitive?.content ?: "?"
                val wind = cur["wind_speed_10m"]?.jsonPrimitive?.content ?: "?"
                "Temp ${temp}°C, Wind ${wind} km/h"
            }
        }.getOrDefault("")
    }

    suspend fun searchWebWithSources(query: String): List<WebSearchResultItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<WebSearchResultItem>()
        val encoded = URLEncoder.encode(query, "UTF-8")
        // Wikipedia OpenSearch (free, structured JSON with canonical URLs)
        runCatching {
            val req = Request.Builder()
                .url("https://en.wikipedia.org/w/api.php?action=opensearch&search=$encoded&limit=5&namespace=0&format=json")
                .header("User-Agent", "RingoAndroidCompanion/1.0")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                if (arr.size >= 4) {
                    val titles = arr[1].jsonArray
                    val descs = arr[2].jsonArray
                    val urls = arr[3].jsonArray
                    for (i in 0 until minOf(titles.size, urls.size)) {
                        results.add(
                            WebSearchResultItem(
                                title = titles[i].jsonPrimitive.content,
                                snippet = descs.getOrNull(i)?.jsonPrimitive?.content.orEmpty(),
                                url = urls[i].jsonPrimitive.content
                            )
                        )
                    }
                }
            }
        }
        results
    }

    suspend fun fetchPublicNewsHeadlines(): List<WebSearchResultItem> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://feeds.bbci.co.uk/news/world/rss.xml")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val xml = resp.body?.string().orEmpty()
                val items = Regex("<item>.*?<title><!\\[CDATA\\[(.*?)]]></title>.*?<link>(.*?)</link>.*?</item>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(xml)
                    .take(8)
                    .map { m -> WebSearchResultItem(m.groupValues[1].trim(), "BBC World News", m.groupValues[2].trim()) }
                    .toList()
                items
            }
        }.getOrDefault(emptyList())
    }

    suspend fun scanDocumentTextFromUri(uri: Uri): Result<String> = suspendCancellableCoroutine { cont ->
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(Result.success(visionText.text))
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
        }.onFailure { e ->
            if (cont.isActive) cont.resume(Result.failure(e))
        }
    }

    suspend fun scanQrFromUri(uri: Uri): Result<List<String>> = suspendCancellableCoroutine { cont ->
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val scanner = BarcodeScanning.getClient()
            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    val values = barcodes.mapNotNull { it.rawValue }
                    if (cont.isActive) cont.resume(Result.success(values))
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
        }.onFailure { e ->
            if (cont.isActive) cont.resume(Result.failure(e))
        }
    }
}
