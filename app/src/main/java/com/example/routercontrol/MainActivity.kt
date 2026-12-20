package com.example.routercontrol

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

// ==================== Data Models ====================

data class Device(
    val name: String,
    val ip: String,
    val mac: String,
    val speedMbps: String? = null,
    val expired: Boolean = false,
    val onlineNow: Boolean = false,
    val blocked: Boolean = false
)

data class DslStats(
    val status: String,
    val mode: String,
    val downKbps: Int,
    val upKbps: Int,
    val maxDownKbps: Int,
    val maxUpKbps: Int,
    val snrDown: String,
    val snrUp: String,
    val attnDown: String,
    val attnUp: String,
    val crcErrors: String
)

data class WifiSettings(
    val ssid: String,
    val configuredChannel: Int, // 0 = Auto, 1..11
    val currentChannel: Int,
    val band: Int,
    val chanWid: Int,
    val ctlBand: Int,
    val txPower: Int,
    val securityMethod: Int
)

data class ChannelReport(
    val countsByChannel: Map<Int, Int>,
    val recommendedChannel: Int,
    val shouldChange: Boolean,
    val reason: String,
    val scannedNeighbors: Int
)

private data class AclState(
    val mode: Int,
    val totalNum: Int,
    val macs: Set<String>
)

// ==================== Router HTTP Client ====================

class RouterClient(private val baseUrl: String = "http://192.168.1.1") {

    private val memoryCookieJar = object : CookieJar {
        private val store = mutableMapOf<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { newCookie ->
                list.removeAll { it.name == newCookie.name }
                list.add(newCookie)
            }
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store[url.host]?.filter { it.expiresAt >= System.currentTimeMillis() }.orEmpty()
    }

    private val http = OkHttpClient.Builder()
        .cookieJar(memoryCookieJar)
        .followRedirects(true)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun String.toPlainMac(): String =
        replace(":", "").replace("-", "").trim().lowercase()

    private fun getPage(path: String): String {
        val req = Request.Builder()
            .url("$baseUrl/$path")
            .header("Referer", "$baseUrl/index.htm")
            .build()
        val html = http.newCall(req).execute().use { it.body?.string().orEmpty() }
        if (html.contains("login.cgi", ignoreCase = true) || html.contains("login.htm", ignoreCase = true)) {
            throw IllegalStateException("انتهت الجلسة، سجل دخول مرة تانية")
        }
        return html
    }

    fun login(user: String, pass: String): Boolean {
        http.newCall(Request.Builder().url("$baseUrl/login.htm").build()).execute().close()

        val body = FormBody.Builder()
            .add("username", user)
            .add("password", pass)
            .add("save", "login")
            .add("submit.htm?login.htm", "Send")
            .build()

        val req = Request.Builder()
            .url("$baseUrl/login.cgi")
            .header("Referer", "$baseUrl/login.htm")
            .header("Origin", baseUrl)
            .post(body)
            .build()

        http.newCall(req).execute().use { res ->
            val responseText = res.body?.string().orEmpty()
            return res.isSuccessful && responseText.contains("index.htm", ignoreCase = true)
        }
    }

    fun getDslStats(): DslStats {
        val html = getPage("adslconfig.htm")

        fun extractRow(label: String): String {
            val regex = Regex(
                """<td[^>]*>\s*${Regex.escape(label)}\s*</td>\s*<td[^>]*>\s*([^<]*?)\s*</td>""",
                RegexOption.IGNORE_CASE
            )
            return regex.find(html)?.groupValues?.get(1)?.trim().orEmpty()
        }

        fun extractKbps(label: String): Int =
            Regex("""(\d+)""").find(extractRow(label))?.groupValues?.get(1)?.toIntOrNull() ?: 0

        return DslStats(
            status = extractRow("Adsl Line Status").ifEmpty { "Unknown" }.removeSuffix("."),
            mode = extractRow("Adsl Mode").ifEmpty { "-" },
            downKbps = extractKbps("Down Stream"),
            upKbps = extractKbps("Up Stream"),
            maxDownKbps = extractKbps("Attainable Down Stream"),
            maxUpKbps = extractKbps("Attainable Up Stream"),
            snrDown = extractRow("SNR Margin Down Stream").ifEmpty { "-" },
            snrUp = extractRow("SNR Margin Up Stream").ifEmpty { "-" },
            attnDown = extractRow("Attenuation Down Stream").ifEmpty { "-" },
            attnUp = extractRow("Attenuation Up Stream").ifEmpty { "-" },
            crcErrors = extractRow("CRC Errors").ifEmpty { "0" }
        )
    }

    fun getWifiSettings(): WifiSettings {
        val basicHtml = getPage("wlbasic.htm")
        val secHtml = getPage("wlwpa.htm")

        val ssid = Regex("""name\s*=\s*["']?ssid["']?[^>]*value\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
            .find(basicHtml)?.groupValues?.get(1) ?: ""

        val defaultChan = Regex("""defaultChan\s*=\s*(\d+)""")
            .find(basicHtml)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        val currentChan = Regex("""Current Channel:</b>\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(basicHtml)?.groupValues?.get(1)?.toIntOrNull() ?: defaultChan

        fun jsVal(name: String, fallback: Int): Int =
            Regex("""document\.wlanSetup\.$name\.value\s*=\s*(\d+)""")
                .find(basicHtml)?.groupValues?.get(1)?.toIntOrNull() ?: fallback

        val method = Regex("""document\.formEncrypt\.method\.value\s*=\s*(\d+)""")
            .find(secHtml)?.groupValues?.get(1)?.toIntOrNull() ?: 6

        return WifiSettings(
            ssid = ssid,
            configuredChannel = defaultChan,
            currentChannel = currentChan,
            band = jsVal("band", 10),
            chanWid = jsVal("chanwid", 2),
            ctlBand = jsVal("ctlband", 0),
            txPower = jsVal("txpower", 0),
            securityMethod = method
        )
    }

    private fun computeRates(bandValue: Int): Pair<Int, Int> {
        val band = when (bandValue) {
            0 -> 1
            1 -> 2
            2 -> 3
            7 -> 8
            9 -> 10
            10 -> 11
            else -> 4
        }
        var basic = 0
        var oper = 0
        if ((band and 1) != 0) {
            basic = basic or 0xf
            oper = oper or 0xf
        }
        if ((band and 2) != 0 || (band and 4) != 0) {
            oper = oper or 0xff0
            if ((band and 1) == 0) basic = 0x1f0
        }
        if ((band and 8) != 0) {
            if ((band and 3) == 0) oper = oper or 0xfff
            basic = when {
                (band and 1) != 0 -> 0xf
                (band and 2) != 0 -> 0x1f0
                else -> 0xf
            }
        }
        oper = oper or basic
        return basic to oper
    }

    fun updateWifiBasic(current: WifiSettings, newSsid: String, newChannel: Int): Boolean {
        val trimmedSsid = newSsid.trim()
        if (trimmedSsid.isEmpty() || trimmedSsid.length > 32) {
            throw IllegalArgumentException("اسم الشبكة لازم يكون بين 1 و 32 حرف")
        }

        val (basicRates, operRates) = computeRates(current.band)
        val builder = FormBody.Builder()
            .add("band", current.band.toString())
            .add("mode", "0")
            .add("ssid", trimmedSsid)
            .add("chan", newChannel.toString())
            .add("txpower", current.txPower.toString())
            .add("chanwid", current.chanWid.toString())
        if (current.chanWid != 0) {
            builder.add("ctlband", current.ctlBand.toString())
        }
        builder
            .add("save", "Apply Changes")
            .add("basicrates", basicRates.toString())
            .add("operrates", operRates.toString())
            .add("submit.htm?wlbasic.htm", "Send")

        val req = Request.Builder()
            .url("$baseUrl/form2WlanSetup.cgi")
            .header("Referer", "$baseUrl/wlbasic.htm")
            .header("Origin", baseUrl)
            .post(builder.build())
            .build()

        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            return res.isSuccessful &&
                !text.contains("Invalid", ignoreCase = true) &&
                !text.contains("login.htm", ignoreCase = true)
        }
    }

    fun updateWifiPassword(current: WifiSettings, newPass: String): Boolean {
        if (newPass.length < 8 || newPass.length > 63) {
            throw IllegalArgumentException("باسورد الواي فاي لازم يكون من 8 إلى 63 حرف")
        }

        val methodToUse = if (current.securityMethod >= 2) current.securityMethod else 6
        val body = FormBody.Builder()
            .add("wlanDisabled", "OFF")
            .add("wpaSSID", "0")
            .add("method", methodToUse.toString())
            .add("wpaAuth", "2")
            .add("pskFormat", "0")
            .add("pskValue", newPass)
            .add("save", "Apply Changes")
            .add("submit.htm?wlwpa.htm", "Send")
            .build()

        val req = Request.Builder()
            .url("$baseUrl/form2WlEncrypt.cgi")
            .header("Referer", "$baseUrl/wlwpa.htm")
            .header("Origin", baseUrl)
            .post(body)
            .build()

        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            return res.isSuccessful &&
                !text.contains("Invalid", ignoreCase = true) &&
                !text.contains("login.htm", ignoreCase = true)
        }
    }

    private fun getAclState(): AclState {
        val html = getPage("wlactrl.htm")
        val mode = Regex("""wlanAcEnabled\.selectedIndex\s*=\s*(\d+)""")
            .find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val totalNum = Regex("""NAME=["']?totalNum["']?\s+VALUE=["']?(\d+)["']?""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val macs = Regex(
            """<input\s+type=["']?radio["']?\s+name=["']?select["']?\s+value=["']?([0-9A-Fa-f]{12})["']?""",
            RegexOption.IGNORE_CASE
        ).findAll(html).map { it.groupValues[1].lowercase() }.toSet()
        return AclState(mode = mode, totalNum = totalNum, macs = macs)
    }

    fun getDevices(): Pair<List<Device>, Int> {
        val wlHtml = getPage("wlclients.htm")
        val dhcpHtml = getPage("dhcpclients.htm")
        val acl = getAclState()

        val wlRegex = Regex(
            """<tr[^>]*><td>(?:<font[^>]*>)?([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})</td><td>(?:<font[^>]*>)?\d+</td><td>(?:<font[^>]*>)?\d+</td><td>(?:<font[^>]*>)?(\d+)</td>""",
            RegexOption.IGNORE_CASE
        )
        val onlineRates = wlRegex.findAll(wlHtml).associate {
            it.groupValues[1].uppercase() to it.groupValues[2]
        }

        val dhcpRegex = Regex(
            """<TR>\s*<TD[^>]*>([^<]*)</TD>\s*<TD[^>]*>(\d{1,3}(?:\.\d{1,3}){3})</TD>\s*<TD[^>]*>([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})</TD>\s*<TD[^>]*>([^<]*)</TD>""",
            RegexOption.IGNORE_CASE
        )

        fun isBlocked(mac: String): Boolean {
            val plain = mac.toPlainMac()
            return when (acl.mode) {
                1 -> plain !in acl.macs
                2 -> plain in acl.macs
                else -> false
            }
        }

        val byMac = linkedMapOf<String, Device>()
        dhcpRegex.findAll(dhcpHtml).forEach { m ->
            val name = m.groupValues[1].trim().ifEmpty { "Unknown" }
            val ip = m.groupValues[2].trim()
            val mac = m.groupValues[3].uppercase()
            val expiry = m.groupValues[4].trim()
            val rate = onlineRates[mac]
            val isExpired = expiry.equals("Expired", ignoreCase = true)

            byMac[mac] = Device(
                name = name,
                ip = ip,
                mac = mac,
                speedMbps = rate,
                expired = isExpired && rate == null,
                onlineNow = rate != null,
                blocked = isBlocked(mac)
            )
        }

        onlineRates.forEach { (mac, rate) ->
            if (mac !in byMac) {
                byMac[mac] = Device(
                    name = "Static Device",
                    ip = "Static IP",
                    mac = mac,
                    speedMbps = rate,
                    expired = false,
                    onlineNow = true,
                    blocked = isBlocked(mac)
                )
            }
        }

        val sorted = byMac.values.sortedWith(
            compareByDescending<Device> { it.onlineNow }
                .thenBy { it.expired }
                .thenBy { it.name.lowercase() }
        )
        return sorted to acl.mode
    }

    fun setBlocked(mac: String, block: Boolean): Boolean {
        val acl = getAclState()
        if (acl.mode == 0) {
            throw IllegalStateException("وضع MAC Filter معطّل (Disable) في الراوتر")
        }

        val plainMac = mac.toPlainMac()
        val shouldAdd = when (acl.mode) {
            1 -> !block
            2 -> block
            else -> return false
        }

        if (shouldAdd && plainMac in acl.macs) return true
        if (!shouldAdd && plainMac !in acl.macs) return true

        val bodyBuilder = FormBody.Builder()
        if (shouldAdd) {
            bodyBuilder
                .add("wlanAcEnabled", acl.mode.toString())
                .add("checkWPS2", "1")
                .add("mac", plainMac)
                .add("addFilterMac", "Add")
                .add("submit.htm?wlactrl.htm", "Send")
        } else {
            bodyBuilder
                .add("select", plainMac)
                .add("totalNum", acl.totalNum.toString())
                .add("deleteSelFilterMac", "Delete Selected")
                .add("submit.htm?wlactrl.htm", "Send")
        }

        val req = Request.Builder()
            .url("$baseUrl/form2WlAc.cgi")
            .header("Referer", "$baseUrl/wlactrl.htm")
            .header("Origin", baseUrl)
            .post(bodyBuilder.build())
            .build()

        http.newCall(req).execute().use { res ->
            val responseText = res.body?.string().orEmpty()
            return res.isSuccessful &&
                !responseText.contains("Invalid", ignoreCase = true) &&
                !responseText.contains("login.htm", ignoreCase = true)
        }
    }
}

// ==================== Wi-Fi Channel Analyzer ====================

private fun freqTo24GHzChannel(freqMhz: Int): Int? = when {
    freqMhz == 2484 -> 14
    freqMhz in 2412..2472 -> (freqMhz - 2407) / 5
    else -> null
}

@Suppress("DEPRECATION")
fun analyzeWifiChannels(context: Context, ownSsid: String, currentChannel: Int): ChannelReport? {
    val hasPerm = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    if (!hasPerm) return null

    val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        ?: return null

    runCatching { wifiManager.startScan() }
    val results = runCatching { wifiManager.scanResults }.getOrDefault(emptyList())

    val neighbors = results.mapNotNull { sr ->
        val ch = freqTo24GHzChannel(sr.frequency) ?: return@mapNotNull null
        val ssid = sr.SSID.orEmpty()
        if (ssid.isNotEmpty() && ssid == ownSsid) return@mapNotNull null
        ch to sr.level
    }

    val candidates = listOf(1, 6, 11)
    val directCounts = candidates.associateWith { c -> neighbors.count { it.first == c } }

    fun interferenceScore(targetChannel: Int): Int {
        var score = 0
        for ((ch, level) in neighbors) {
            val dist = abs(targetChannel - ch)
            if (dist <= 3) {
                val strength = (100 + level).coerceIn(5, 80)
                score += (4 - dist) * strength
            }
        }
        return score
    }

    val scores = candidates.associateWith { interferenceScore(it) }
    val bestChannel = candidates.minByOrNull { scores[it] ?: 0 } ?: 1
    val bestScore = scores[bestChannel] ?: 0
    val currentScore = interferenceScore(if (currentChannel in 1..14) currentChannel else bestChannel)

    val isNonStandard = currentChannel !in candidates && currentChannel != 0
    val currentDirect = neighbors.count { abs(it.first - currentChannel) <= 1 }
    val bestDirect = directCounts[bestChannel] ?: 0

    val shouldChange: Boolean
    val reason: String
    when {
        isNonStandard -> {
            shouldChange = true
            reason = "القناة الحالية ($currentChannel) متداخلة مع قنوات أخرى؛ يُنصح بالتحويل إلى Channel $bestChannel (عدد الشبكات القريبة: $bestDirect)"
        }
        currentChannel == 0 -> {
            shouldChange = true
            reason = "القناة مضبوطة على Auto؛ أنسب قناة هادئة حالياً حسب شبكات الجيران هي Channel $bestChannel"
        }
        bestChannel != currentChannel && currentScore > bestScore * 1.3 + 20 -> {
            shouldChange = true
            reason = "القناة الحالية ($currentChannel) مزدحمة ($currentDirect شبكات متداخلة) — Channel $bestChannel أهدأ ($bestDirect شبكات)"
        }
        else -> {
            shouldChange = false
            reason = "القناة الحالية ($currentChannel) ممتازة وهادئة مقارنة بباقي القنوات"
        }
    }

    return ChannelReport(
        countsByChannel = directCounts,
        recommendedChannel = bestChannel,
        shouldChange = shouldChange,
        reason = reason,
        scannedNeighbors = neighbors.size
    )
}

private fun formatMbps(kbps: Int): String =
    String.format(Locale.US, "%.1f", kbps / 1000.0)

// ==================== Theme & Activity ====================

private val LightColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4FF),
    onPrimaryContainer = Color(0xFF001C3B),
    secondary = Color(0xFF00838F),
    secondaryContainer = Color(0xFFB2EBF2),
    background = Color(0xFFF5F7FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFECEFF5)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF002F65),
    primaryContainer = Color(0xFF0D47A1),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF4DD0E1),
    secondaryContainer = Color(0xFF004F58),
    background = Color(0xFF0F141C),
    surface = Color(0xFF18202C),
    surfaceVariant = Color(0xFF232D3D)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RouterApp()
                }
            }
        }
    }
}

// ==================== Main App UI ====================

private enum class AppTab(val label: String, val icon: ImageVector) {
    DASHBOARD("الرئيسية", Icons.Default.Speed),
    DEVICES("الأجهزة", Icons.Default.Devices),
    WIFI("الواي فاي", Icons.Default.Wifi)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouterApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("router_prefs", Context.MODE_PRIVATE) }
    val client = remember { RouterClient() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var loggedIn by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf(prefs.getString("user", "admin") ?: "admin") }
    var pass by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var rememberCreds by remember { mutableStateOf(prefs.getBoolean("remember", false)) }
    var loading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf("") }

    var activeTab by remember { mutableStateOf(AppTab.DASHBOARD) }
    var dslStats by remember { mutableStateOf<DslStats?>(null) }
    var wifiSettings by remember { mutableStateOf<WifiSettings?>(null) }
    var devices by remember { mutableStateOf(listOf<Device>()) }
    var aclMode by remember { mutableStateOf(1) }
    var channelReport by remember { mutableStateOf<ChannelReport?>(null) }

    fun showMessage(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun runChannelScan(wifi: WifiSettings?) {
        val currentCh = wifi?.currentChannel ?: 0
        val ownSsid = wifi?.ssid.orEmpty()
        channelReport = analyzeWifiChannels(context, ownSsid, currentCh)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runChannelScan(wifiSettings)
            showMessage("تم فحص القنوات بنجاح")
        } else {
            showMessage("محتاجين إذن الموقع عشان أندرويد يسمح بفحص شبكات الجيران")
        }
    }

    suspend fun refreshAll() {
        val (dsl, wifi, devPair) = withContext(Dispatchers.IO) {
            Triple(client.getDslStats(), client.getWifiSettings(), client.getDevices())
        }
        dslStats = dsl
        wifiSettings = wifi
        devices = devPair.first
        aclMode = devPair.second
        runChannelScan(wifi)
    }

    fun performLogin() {
        scope.launch {
            loading = true
            loginError = ""
            try {
                val ok = withContext(Dispatchers.IO) { client.login(user.trim(), pass) }
                if (ok) {
                    prefs.edit().apply {
                        putBoolean("remember", rememberCreds)
                        putString("user", user.trim())
                        if (rememberCreds) putString("pass", pass) else remove("pass")
                    }.apply()
                    refreshAll()
                    loggedIn = true
                } else {
                    loginError = "اسم المستخدم أو كلمة المرور غير صحيحة"
                }
            } catch (e: Exception) {
                loginError = "تعذر الاتصال بالراوتر: ${e.message}"
            } finally {
                loading = false
            }
        }
    }

    if (!loggedIn) {
        LoginScreen(
            user = user,
            pass = pass,
            rememberCreds = rememberCreds,
            loading = loading,
            error = loginError,
            onUserChange = { user = it },
            onPassChange = { pass = it },
            onRememberChange = { rememberCreds = it },
            onLogin = ::performLogin
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Nasr's home router", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val onlineCount = devices.count { it.onlineNow }
                        Text(
                            "متصل واي فاي: $onlineCount • سرعة ${dslStats?.let { formatMbps(it.downKbps) } ?: "-"} Mbps",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !loading,
                        onClick = {
                            scope.launch {
                                loading = true
                                try {
                                    refreshAll()
                                    showMessage("تم تحديث البيانات")
                                } catch (e: Exception) {
                                    showMessage("خطأ: ${e.message}")
                                    if (e.message?.contains("الجلسة") == true) loggedIn = false
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث")
                    }
                    IconButton(onClick = { loggedIn = false }) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "خروج")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }

            when (activeTab) {
                AppTab.DASHBOARD -> DashboardTab(
                    dsl = dslStats,
                    wifi = wifiSettings,
                    report = channelReport,
                    deviceCount = devices.count { it.onlineNow },
                    onScanChannels = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            runChannelScan(wifiSettings)
                            showMessage("تم تحديث فحص القنوات")
                        } else {
                            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    },
                    onApplyRecommendedChannel = { targetCh ->
                        val current = wifiSettings ?: return@DashboardTab
                        scope.launch {
                            loading = true
                            try {
                                val ok = withContext(Dispatchers.IO) {
                                    client.updateWifiBasic(current, current.ssid, targetCh)
                                }
                                if (ok) {
                                    showMessage("تم تحويل القناة إلى Channel $targetCh (قد يفصل الواي فاي 5 ثواني)")
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage("فشل تغيير القناة")
                                }
                            } catch (e: Exception) {
                                showMessage("خطأ: ${e.message}")
                            } finally {
                                loading = false
                            }
                        }
                    }
                )

                AppTab.DEVICES -> DevicesTab(
                    devices = devices,
                    aclMode = aclMode,
                    onToggleBlock = { device, want ->
                        scope.launch {
                            try {
                                val ok = withContext(Dispatchers.IO) {
                                    client.setBlocked(device.mac, want)
                                }
                                if (ok) {
                                    devices = devices.map {
                                        if (it.mac == device.mac) it.copy(blocked = want) else it
                                    }
                                    showMessage(if (want) "تم حظر ${device.name}" else "تم السماح لـ ${device.name}")
                                } else {
                                    showMessage("فشل تنفيذ الأمر")
                                }
                            } catch (e: Exception) {
                                showMessage("خطأ: ${e.message}")
                            }
                        }
                    }
                )

                AppTab.WIFI -> WifiSettingsTab(
                    wifi = wifiSettings,
                    loading = loading,
                    onSaveBasic = { newSsid, newChan ->
                        val current = wifiSettings ?: return@WifiSettingsTab
                        scope.launch {
                            loading = true
                            try {
                                val ok = withContext(Dispatchers.IO) {
                                    client.updateWifiBasic(current, newSsid, newChan)
                                }
                                if (ok) {
                                    showMessage("تم حفظ الاسم والقناة بنجاح (الواي فاي بيعيد التشغيل)")
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage("فشل حفظ إعدادات الواي فاي")
                                }
                            } catch (e: Exception) {
                                showMessage("خطأ: ${e.message}")
                            } finally {
                                loading = false
                            }
                        }
                    },
                    onSavePassword = { newPass ->
                        val current = wifiSettings ?: return@WifiSettingsTab
                        scope.launch {
                            loading = true
                            try {
                                val ok = withContext(Dispatchers.IO) {
                                    client.updateWifiPassword(current, newPass)
                                }
                                if (ok) {
                                    showMessage("تم تغيير باسورد الواي فاي بنجاح")
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage("فشل تغيير الباسورد")
                                }
                            } catch (e: Exception) {
                                showMessage("خطأ: ${e.message}")
                            } finally {
                                loading = false
                            }
                        }
                    }
                )
            }
        }
    }
}

// ==================== Login Screen ====================

@Composable
fun LoginScreen(
    user: String,
    pass: String,
    rememberCreds: Boolean,
    loading: Boolean,
    error: String,
    onUserChange: (String) -> Unit,
    onPassChange: (String) -> Unit,
    onRememberChange: (Boolean) -> Unit,
    onLogin: () -> Unit
) {
    var showPass by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Card(
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Router,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text("Nasr's home router", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("اتصل بشبكة الواي فاي ثم سجل الدخول", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                OutlinedTextField(
                    value = user,
                    onValueChange = onUserChange,
                    label = { Text("اسم المستخدم") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = pass,
                    onValueChange = onPassChange,
                    label = { Text("كلمة مرور الراوتر") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(
                                if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = rememberCreds, onCheckedChange = onRememberChange)
                    Text("حفظ كلمة المرور على الموبايل", style = MaterialTheme.typography.bodyMedium)
                }

                if (error.isNotEmpty()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Button(
                    onClick = onLogin,
                    enabled = !loading && user.isNotBlank() && pass.isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (loading) "جاري الاتصال..." else "تسجيل الدخول")
                }
            }
        }
    }
}

// ==================== Tab 1: Dashboard ====================

@Composable
fun DashboardTab(
    dsl: DslStats?,
    wifi: WifiSettings?,
    report: ChannelReport?,
    deviceCount: Int,
    onScanChannels: () -> Unit,
    onApplyRecommendedChannel: (Int) -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1) DSL Speed Card
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("سرعة وجودة خط الإنترنت", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    val isShowtime = dsl?.status?.contains("SHOWTIME", ignoreCase = true) == true
                    Surface(
                        color = if (isShowtime) Color(0xFF1B5E20).copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = dsl?.status ?: "-",
                            color = if (isShowtime) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SpeedBox(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.ArrowDownward,
                        title = "التحميل (Download)",
                        speed = "${dsl?.let { formatMbps(it.downKbps) } ?: "-"} Mbps",
                        sub = "أقصى تحمل: ${dsl?.let { formatMbps(it.maxDownKbps) } ?: "-"} Mbps",
                        accent = MaterialTheme.colorScheme.primary
                    )
                    SpeedBox(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.ArrowUpward,
                        title = "الرفع (Upload)",
                        speed = "${dsl?.let { formatMbps(it.upKbps) } ?: "-"} Mbps",
                        sub = "أقصى تحمل: ${dsl?.let { formatMbps(it.maxUpKbps) } ?: "-"} Mbps",
                        accent = MaterialTheme.colorScheme.secondary
                    )
                }

                HorizontalDivider()

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniStat("النوع", dsl?.mode?.substringBefore(" ") ?: "-")
                    MiniStat("SNR (D/U)", "${dsl?.snrDown ?: "-"} / ${dsl?.snrUp ?: "-"}")
                    MiniStat("الأخطاء CRC", dsl?.crcErrors ?: "0")
                }
            }
        }

        // 2) Wi-Fi & Channel Recommendation Card
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("حالة الواي فاي والقناة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("$deviceCount متصلين", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniStat("اسم الشبكة", wifi?.ssid?.ifEmpty { "-" } ?: "-")
                    MiniStat("القناة الحالية", "Channel ${wifi?.currentChannel ?: "-"}")
                    MiniStat("عرض القناة", when (wifi?.chanWid) { 0 -> "20 MHz"; 1 -> "40 MHz"; else -> "20/40 MHz" })
                }

                HorizontalDivider()

                // Channel Advisor Box
                val currentCh = wifi?.currentChannel ?: 0
                val fallbackNonStandard = currentCh !in listOf(1, 6, 11) && currentCh != 0
                val showWarning = report?.shouldChange ?: fallbackNonStandard
                val recCh = report?.recommendedChannel ?: 11

                Surface(
                    color = if (showWarning) Color(0xFFFF8F00).copy(alpha = 0.13f) else Color(0xFF2E7D32).copy(alpha = 0.12f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (showWarning) Icons.Default.AutoAwesome else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (showWarning) Color(0xFFE65100) else Color(0xFF2E7D32)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (showWarning) "توصية لتحسين الواي فاي" else "القناة الحالية ممتازة",
                                fontWeight = FontWeight.Bold,
                                color = if (showWarning) Color(0xFFE65100) else Color(0xFF2E7D32)
                            )
                        }

                        Text(
                            text = report?.reason ?: if (fallbackNonStandard) {
                                "أنت حالياً على Channel $currentCh وهي قناة متداخلة مع قنوات أخرى. اضغط \"فحص الجيران\" لاختيار أنسب قناة بين 1 و 6 و 11."
                            } else {
                                "اضغط \"فحص الجيران\" لقراءة زحمة شبكات الجيران حواليك بالموبايل."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )

                        if (report != null) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 6, 11).forEach { ch ->
                                    val count = report.countsByChannel[ch] ?: 0
                                    val isRec = ch == report.recommendedChannel
                                    AssistChip(
                                        onClick = { onApplyRecommendedChannel(ch) },
                                        label = { Text("Ch $ch: $count${if (isRec) " ★" else ""}") }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onScanChannels, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("فحص الجيران")
                            }
                            if (showWarning) {
                                Button(
                                    onClick = { onApplyRecommendedChannel(recCh) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("حوّل لـ Ch $recCh")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedBox(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    speed: String,
    sub: String,
    accent: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(speed, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = accent)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

// ==================== Tab 2: Devices ====================

private enum class DeviceFilter(val label: String) {
    ALL("الكل"),
    ONLINE("متصل الآن"),
    BLOCKED("محظور")
}

@Composable
fun DevicesTab(
    devices: List<Device>,
    aclMode: Int,
    onToggleBlock: (Device, Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(DeviceFilter.ALL) }
    var pendingConfirm by remember { mutableStateOf<Pair<Device, Boolean>?>(null) }

    val filtered = remember(devices, query, filter) {
        devices.filter { d ->
            val matchesFilter = when (filter) {
                DeviceFilter.ALL -> true
                DeviceFilter.ONLINE -> d.onlineNow
                DeviceFilter.BLOCKED -> d.blocked
            }
            val q = query.trim()
            val matchesQuery = q.isEmpty() ||
                d.name.contains(q, ignoreCase = true) ||
                d.ip.contains(q, ignoreCase = true) ||
                d.mac.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث باسم الجهاز أو IP أو MAC...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DeviceFilter.entries.forEach { f ->
                val count = when (f) {
                    DeviceFilter.ALL -> devices.size
                    DeviceFilter.ONLINE -> devices.count { it.onlineNow }
                    DeviceFilter.BLOCKED -> devices.count { it.blocked }
                }
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text("${f.label} ($count)") }
                )
            }
        }

        if (aclMode == 0) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Text(
                    "تنبيه: MAC Filter معطّل حالياً في الراوتر (Disable).",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(filtered, key = { it.mac }) { d ->
                Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(14.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (d.onlineNow) Color(0xFF2E7D32) else Color.Gray.copy(alpha = 0.5f))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = d.name,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (d.speedMbps != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            "${d.speedMbps} Mbps",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                "${d.ip}  •  ${d.mac}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = d.blocked,
                            onCheckedChange = { want ->
                                if (want) pendingConfirm = d to true else onToggleBlock(d, false)
                            }
                        )
                    }
                }
            }
        }
    }

    pendingConfirm?.let { (dev, want) ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text("تأكيد حظر الجهاز") },
            text = {
                Text("هل أنت متأكد من حظر \"${dev.name}\" (${dev.mac})؟\nلو ده موبايلك الحالي هيفصل الواي فاي فوراً.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        pendingConfirm = null
                        onToggleBlock(dev, want)
                    }
                ) { Text("حظر") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text("إلغاء") }
            }
        )
    }
}

// ==================== Tab 3: Wi-Fi Settings ====================

@Composable
fun WifiSettingsTab(
    wifi: WifiSettings?,
    loading: Boolean,
    onSaveBasic: (String, Int) -> Unit,
    onSavePassword: (String) -> Unit
) {
    var ssid by remember(wifi?.ssid) { mutableStateOf(wifi?.ssid ?: "") }
    var selectedChan by remember(wifi?.configuredChannel) { mutableStateOf(wifi?.configuredChannel ?: 0) }
    var newPass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var confirmPassDialog by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // SSID & Channel Card
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("اسم الشبكة والقناة (Channel)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text("اسم شبكة الواي فاي (SSID)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("اختر القناة (أفضل قنوات بدون تداخل: 1 ، 6 ، 11):", style = MaterialTheme.typography.labelMedium)

                val channels = listOf(0) + (1..11).toList()
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    channels.forEach { ch ->
                        val label = when (ch) {
                            0 -> "Auto"
                            1, 6, 11 -> "$ch ★"
                            else -> "$ch"
                        }
                        FilterChip(
                            selected = selectedChan == ch,
                            onClick = { selectedChan = ch },
                            label = { Text(label) }
                        )
                    }
                }

                Button(
                    onClick = { onSaveBasic(ssid, selectedChan) },
                    enabled = !loading && ssid.isNotBlank() && wifi != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("حفظ الاسم والقناة")
                }
            }
        }

        // Password Card
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("تغيير باسورد الواي فاي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = newPass,
                    onValueChange = { newPass = it },
                    label = { Text("كلمة المرور الجديدة (8 أحرف على الأقل)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(
                                if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                val validPass = newPass.length in 8..63
                Button(
                    onClick = { confirmPassDialog = true },
                    enabled = !loading && validPass && wifi != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("تغيير باسورد الواي فاي")
                }
            }
        }
    }

    if (confirmPassDialog) {
        AlertDialog(
            onDismissRequest = { confirmPassDialog = false },
            title = { Text("تأكيد تغيير الباسورد") },
            text = { Text("بعد حفظ الباسورد الجديد، كل الأجهزة هتفصل وهتحتاج تدخل الباسورد الجديد عشان تتصل بالواي فاي.") },
            confirmButton = {
                Button(onClick = {
                    confirmPassDialog = false
                    onSavePassword(newPass)
                    newPass = ""
                }) { Text("تأكيد التغيير") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPassDialog = false }) { Text("إلغاء") }
            }
        )
    }
}