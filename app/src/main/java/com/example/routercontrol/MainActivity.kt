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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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

// ==================== Typography ====================

private val AppFontFamily = FontFamily(
    Font(R.font.app_font_regular, FontWeight.Normal),
    Font(R.font.app_font_medium, FontWeight.Medium),
    Font(R.font.app_font_bold, FontWeight.Bold)
)

private val BaseTypo = Typography()
private val AppTypography = Typography(
    displayLarge = BaseTypo.displayLarge.copy(fontFamily = AppFontFamily),
    displayMedium = BaseTypo.displayMedium.copy(fontFamily = AppFontFamily),
    displaySmall = BaseTypo.displaySmall.copy(fontFamily = AppFontFamily),
    headlineLarge = BaseTypo.headlineLarge.copy(fontFamily = AppFontFamily),
    headlineMedium = BaseTypo.headlineMedium.copy(fontFamily = AppFontFamily),
    headlineSmall = BaseTypo.headlineSmall.copy(fontFamily = AppFontFamily),
    titleLarge = BaseTypo.titleLarge.copy(fontFamily = AppFontFamily),
    titleMedium = BaseTypo.titleMedium.copy(fontFamily = AppFontFamily),
    titleSmall = BaseTypo.titleSmall.copy(fontFamily = AppFontFamily),
    bodyLarge = BaseTypo.bodyLarge.copy(fontFamily = AppFontFamily),
    bodyMedium = BaseTypo.bodyMedium.copy(fontFamily = AppFontFamily),
    bodySmall = BaseTypo.bodySmall.copy(fontFamily = AppFontFamily),
    labelLarge = BaseTypo.labelLarge.copy(fontFamily = AppFontFamily),
    labelMedium = BaseTypo.labelMedium.copy(fontFamily = AppFontFamily),
    labelSmall = BaseTypo.labelSmall.copy(fontFamily = AppFontFamily)
)

// ==================== Localized Strings ====================

private class Strings(val isAr: Boolean) {
    val appTitle = "Nasr's home router"
    val tabDashboard = if (isAr) "الرئيسية" else "Dashboard"
    val tabDevices = if (isAr) "الأجهزة" else "Devices"
    val tabWifi = if (isAr) "الواي فاي" else "Wi-Fi"

    val loginSubtitle = if (isAr) "اتصل بشبكة الواي فاي ثم سجل الدخول" else "Connect to your Wi-Fi network and sign in"
    val username = if (isAr) "اسم المستخدم" else "Username"
    val routerPassword = if (isAr) "كلمة مرور الراوتر" else "Router Password"
    val rememberPassword = if (isAr) "حفظ كلمة المرور على الموبايل" else "Remember password on device"
    val signIn = if (isAr) "تسجيل الدخول" else "Sign In"
    val connecting = if (isAr) "جاري الاتصال..." else "Connecting..."
    val badCreds = if (isAr) "اسم المستخدم أو كلمة المرور غير صحيحة" else "Invalid username or password"
    fun connErr(msg: String?) = if (isAr) "تعذر الاتصال بالراوتر: $msg" else "Connection error: $msg"

    fun subtitle(online: Int, downMbps: String) =
        if (isAr) "$online متصل • $downMbps Mbps" else "$online online • $downMbps Mbps"

    val refreshed = if (isAr) "تم تحديث البيانات" else "Refreshed"
    val sessionExpired = if (isAr) "انتهت الجلسة، سجل دخول مرة تانية" else "Session expired, please sign in again"
    val locationNeeded = if (isAr) "محتاجين إذن الموقع عشان أندرويد يسمح بفحص شبكات الجيران" else "Location permission is required to scan nearby Wi-Fi networks"
    val scanDone = if (isAr) "تم فحص القنوات بنجاح" else "Channel scan updated"

    val lineTitle = if (isAr) "سرعة وجودة خط الإنترنت" else "Internet Line & Speed"
    val download = if (isAr) "التحميل" else "Download"
    val upload = if (isAr) "الرفع" else "Upload"
    fun maxCap(mbps: String) = if (isAr) "أقصى تحمل: $mbps Mbps" else "Max capacity: $mbps Mbps"
    val lineMode = if (isAr) "النوع" else "Mode"
    val crcErrors = if (isAr) "أخطاء CRC" else "CRC Errors"

    val wifiStatusTitle = if (isAr) "حالة الواي فاي والقناة" else "Wi-Fi & Channel"
    fun connectedCount(n: Int) = if (isAr) "$n متصلين" else "$n connected"
    val networkName = if (isAr) "اسم الشبكة" else "Network Name"
    val currentChannel = if (isAr) "القناة الحالية" else "Current Channel"
    val channelWidth = if (isAr) "عرض القناة" else "Channel Width"

    val advisorWarn = if (isAr) "توصية لتحسين الواي فاي" else "Channel Optimization Recommended"
    val advisorGood = if (isAr) "القناة الحالية ممتازة" else "Current Channel is Optimal"
    val scanNeighbors = if (isAr) "فحص الجيران" else "Scan Neighbors"
    fun switchTo(ch: Int) = if (isAr) "حوّل لـ Ch $ch" else "Switch to Ch $ch"
    fun switchedMsg(ch: Int) = if (isAr) "تم تحويل القناة إلى Channel $ch (قد يفصل الواي فاي 5 ثواني)" else "Switched to Channel $ch (Wi-Fi may reconnect in ~5s)"
    val switchFailed = if (isAr) "فشل تغيير القناة" else "Failed to change channel"

    fun nonStandardReason(cur: Int, best: Int, bestCount: Int) = if (isAr)
        "القناة الحالية ($cur) متداخلة مع قنوات أخرى؛ يُنصح بالتحويل إلى Channel $best (الشبكات القريبة: $bestCount)"
    else
        "Channel $cur overlaps adjacent channels; switch to Channel $best ($bestCount nearby networks)"

    fun autoReason(best: Int) = if (isAr)
        "القناة مضبوطة على Auto؛ أنسب قناة هادئة حالياً حسب شبكات الجيران هي Channel $best"
    else
        "Channel is set to Auto; clearest channel nearby right now is Channel $best"

    fun crowdedReason(cur: Int, curCount: Int, best: Int, bestCount: Int) = if (isAr)
        "القناة الحالية ($cur) مزدحمة ($curCount شبكات متداخلة) — Channel $best أهدأ ($bestCount شبكات)"
    else
        "Channel $cur is crowded ($curCount overlapping networks) — Channel $best is cleaner ($bestCount)"

    fun optimalReason(cur: Int) = if (isAr)
        "القناة الحالية ($cur) ممتازة وهادئة مقارنة بباقي القنوات"
    else
        "Channel $cur is already optimal with minimal interference"

    fun noScanNonStd(cur: Int) = if (isAr)
        "أنت حالياً على Channel $cur وهي قناة متداخلة. اضغط \"فحص الجيران\" لاختيار أنسب قناة بين 1 و 6 و 11."
    else
        "You are on overlapping Channel $cur. Tap \"Scan Neighbors\" to find the cleanest channel among 1, 6, and 11."

    val noScanPrompt = if (isAr)
        "اضغط \"فحص الجيران\" لقراءة زحمة شبكات الجيران حواليك بالموبايل."
    else
        "Tap \"Scan Neighbors\" to measure nearby Wi-Fi congestion."

    val searchHint = if (isAr) "ابحث باسم الجهاز أو IP أو MAC..." else "Search by name, IP, or MAC..."
    val filterAll = if (isAr) "الكل" else "All"
    val filterOnline = if (isAr) "متصل الآن" else "Online"
    val filterBlocked = if (isAr) "محظور" else "Blocked"
    val macDisabledWarn = if (isAr) "تنبيه: MAC Filter معطّل حالياً في الراوتر (Disable)." else "Note: MAC Filter is currently disabled on the router."
    val confirmBlockTitle = if (isAr) "تأكيد حظر الجهاز" else "Confirm Block Device"
    fun confirmBlockMsg(name: String, mac: String) = if (isAr)
        "هل أنت متأكد من حظر \"$name\" ($mac)؟\nلو ده موبايلك الحالي هيفصل الواي فاي فوراً."
    else
        "Block \"$name\" ($mac)?\nIf this is your current phone, Wi-Fi will disconnect immediately."
    val blockBtn = if (isAr) "حظر" else "Block"
    val cancelBtn = if (isAr) "إلغاء" else "Cancel"
    fun blockedToast(name: String) = if (isAr) "تم حظر $name" else "Blocked $name"
    fun allowedToast(name: String) = if (isAr) "تم السماح لـ $name" else "Allowed $name"
    val cmdFailed = if (isAr) "فشل تنفيذ الأمر" else "Command failed"

    val wifiBasicTitle = if (isAr) "اسم الشبكة والقناة (Channel)" else "Network Name & Channel"
    val ssidLabel = if (isAr) "اسم شبكة الواي فاي (SSID)" else "Wi-Fi Name (SSID)"
    val selectChannelHint = if (isAr) "اختر القناة (أفضل قنوات بدون تداخل: 1 ، 6 ، 11):" else "Select Channel (best non-overlapping: 1, 6, 11):"
    val saveBasicBtn = if (isAr) "حفظ الاسم والقناة" else "Save Name & Channel"
    val basicSaved = if (isAr) "تم حفظ الاسم والقناة بنجاح (الواي فاي بيعيد التشغيل)" else "SSID & Channel saved (Wi-Fi restarting)"
    val basicFailed = if (isAr) "فشل حفظ إعدادات الواي فاي" else "Failed to save Wi-Fi settings"

    val wifiPassTitle = if (isAr) "تغيير باسورد الواي فاي" else "Change Wi-Fi Password"
    val newPassLabel = if (isAr) "كلمة المرور الجديدة (8 أحرف على الأقل)" else "New Password (8–63 characters)"
    val changePassBtn = if (isAr) "تغيير باسورد الواي فاي" else "Change Wi-Fi Password"
    val confirmPassTitle = if (isAr) "تأكيد تغيير الباسورد" else "Confirm Password Change"
    val confirmPassMsg = if (isAr)
        "بعد حفظ الباسورد الجديد، كل الأجهزة هتفصل وهتحتاج تدخل الباسورد الجديد عشان تتصل بالواي فاي."
    else
        "All devices will disconnect after saving and will need the new password to reconnect."
    val confirmBtn = if (isAr) "تأكيد التغيير" else "Confirm"
    val passSaved = if (isAr) "تم تغيير باسورد الواي فاي بنجاح" else "Wi-Fi password updated"
    val passFailed = if (isAr) "فشل تغيير الباسورد" else "Failed to change password"
}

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
    val crcErrors: String
)

data class WifiSettings(
    val ssid: String,
    val configuredChannel: Int,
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
    val reason: String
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
            throw IllegalStateException("SESSION_EXPIRED")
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
            throw IllegalArgumentException("SSID must be 1–32 characters")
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
            throw IllegalArgumentException("Password must be 8–63 characters")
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
            throw IllegalStateException("MAC Filter is disabled on router")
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
private fun analyzeWifiChannels(
    context: Context,
    ownSsid: String,
    currentChannel: Int,
    s: Strings
): ChannelReport? {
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
            reason = s.nonStandardReason(currentChannel, bestChannel, bestDirect)
        }
        currentChannel == 0 -> {
            shouldChange = true
            reason = s.autoReason(bestChannel)
        }
        bestChannel != currentChannel && currentScore > bestScore * 1.3 + 20 -> {
            shouldChange = true
            reason = s.crowdedReason(currentChannel, currentDirect, bestChannel, bestDirect)
        }
        else -> {
            shouldChange = false
            reason = s.optimalReason(currentChannel)
        }
    }

    return ChannelReport(
        countsByChannel = directCounts,
        recommendedChannel = bestChannel,
        shouldChange = shouldChange,
        reason = reason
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
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
                typography = AppTypography
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RouterApp()
                }
            }
        }
    }
}

// ==================== Main App UI ====================

private enum class AppTab(val icon: ImageVector) {
    DASHBOARD(Icons.Default.Speed),
    DEVICES(Icons.Default.Devices),
    WIFI(Icons.Default.Wifi)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouterApp() {
    val context = LocalContext.current
    val isArabic = Locale.getDefault().language == "ar"
    val s = remember(isArabic) { Strings(isArabic) }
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

    fun formatErr(e: Exception): String =
        if (e.message == "SESSION_EXPIRED") s.sessionExpired else (e.message ?: "Error")

    fun runChannelScan(wifi: WifiSettings?) {
        val currentCh = wifi?.currentChannel ?: 0
        val ownSsid = wifi?.ssid.orEmpty()
        channelReport = analyzeWifiChannels(context, ownSsid, currentCh, s)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runChannelScan(wifiSettings)
            showMessage(s.scanDone)
        } else {
            showMessage(s.locationNeeded)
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
                    loginError = s.badCreds
                }
            } catch (e: Exception) {
                loginError = s.connErr(e.message)
            } finally {
                loading = false
            }
        }
    }

    if (!loggedIn) {
        LoginScreen(
            s = s,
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
                        Text(s.appTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val onlineCount = devices.count { it.onlineNow }
                        val downText = dslStats?.let { formatMbps(it.downKbps) } ?: "-"
                        Text(
                            s.subtitle(onlineCount, downText),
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
                                    showMessage(s.refreshed)
                                } catch (e: Exception) {
                                    showMessage(formatErr(e))
                                    if (e.message == "SESSION_EXPIRED") loggedIn = false
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { loggedIn = false }) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "Logout")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    val label = when (tab) {
                        AppTab.DASHBOARD -> s.tabDashboard
                        AppTab.DEVICES -> s.tabDevices
                        AppTab.WIFI -> s.tabWifi
                    }
                    NavigationBarItem(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        icon = { Icon(tab.icon, contentDescription = label) },
                        label = { Text(label) }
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
                    s = s,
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
                            showMessage(s.scanDone)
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
                                    showMessage(s.switchedMsg(targetCh))
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage(s.switchFailed)
                                }
                            } catch (e: Exception) {
                                showMessage(formatErr(e))
                            } finally {
                                loading = false
                            }
                        }
                    }
                )

                AppTab.DEVICES -> DevicesTab(
                    s = s,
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
                                    showMessage(if (want) s.blockedToast(device.name) else s.allowedToast(device.name))
                                } else {
                                    showMessage(s.cmdFailed)
                                }
                            } catch (e: Exception) {
                                showMessage(formatErr(e))
                            }
                        }
                    }
                )

                AppTab.WIFI -> WifiSettingsTab(
                    s = s,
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
                                    showMessage(s.basicSaved)
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage(s.basicFailed)
                                }
                            } catch (e: Exception) {
                                showMessage(formatErr(e))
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
                                    showMessage(s.passSaved)
                                    runCatching { refreshAll() }
                                } else {
                                    showMessage(s.passFailed)
                                }
                            } catch (e: Exception) {
                                showMessage(formatErr(e))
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
private fun LoginScreen(
    s: Strings,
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

                Text(s.appTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(s.loginSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                OutlinedTextField(
                    value = user,
                    onValueChange = onUserChange,
                    label = { Text(s.username) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = pass,
                    onValueChange = onPassChange,
                    label = { Text(s.routerPassword) },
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
                    Text(s.rememberPassword, style = MaterialTheme.typography.bodyMedium)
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
                    Text(if (loading) s.connecting else s.signIn)
                }
            }
        }
    }
}

// ==================== Tab 1: Dashboard ====================

@Composable
private fun DashboardTab(
    s: Strings,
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
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(s.lineTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
                        title = s.download,
                        speed = "${dsl?.let { formatMbps(it.downKbps) } ?: "-"} Mbps",
                        sub = s.maxCap(dsl?.let { formatMbps(it.maxDownKbps) } ?: "-"),
                        accent = MaterialTheme.colorScheme.primary
                    )
                    SpeedBox(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.ArrowUpward,
                        title = s.upload,
                        speed = "${dsl?.let { formatMbps(it.upKbps) } ?: "-"} Mbps",
                        sub = s.maxCap(dsl?.let { formatMbps(it.maxUpKbps) } ?: "-"),
                        accent = MaterialTheme.colorScheme.secondary
                    )
                }

                HorizontalDivider()

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniStat(s.lineMode, dsl?.mode?.substringBefore(" ") ?: "-")
                    MiniStat("SNR (D/U)", "${dsl?.snrDown ?: "-"} / ${dsl?.snrUp ?: "-"}")
                    MiniStat(s.crcErrors, dsl?.crcErrors ?: "0")
                }
            }
        }

        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(s.wifiStatusTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(s.connectedCount(deviceCount), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MiniStat(s.networkName, wifi?.ssid?.ifEmpty { "-" } ?: "-")
                    MiniStat(s.currentChannel, "Ch ${wifi?.currentChannel ?: "-"}")
                    MiniStat(s.channelWidth, when (wifi?.chanWid) { 0 -> "20 MHz"; 1 -> "40 MHz"; else -> "20/40 MHz" })
                }

                HorizontalDivider()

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
                                text = if (showWarning) s.advisorWarn else s.advisorGood,
                                fontWeight = FontWeight.Bold,
                                color = if (showWarning) Color(0xFFE65100) else Color(0xFF2E7D32)
                            )
                        }

                        Text(
                            text = report?.reason ?: if (fallbackNonStandard) s.noScanNonStd(currentCh) else s.noScanPrompt,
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
                                Text(s.scanNeighbors)
                            }
                            if (showWarning) {
                                Button(
                                    onClick = { onApplyRecommendedChannel(recCh) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(s.switchTo(recCh))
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

private enum class DeviceFilter {
    ALL, ONLINE, BLOCKED
}

@Composable
private fun DevicesTab(
    s: Strings,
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
            placeholder = { Text(s.searchHint) },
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
                val label = when (f) {
                    DeviceFilter.ALL -> s.filterAll
                    DeviceFilter.ONLINE -> s.filterOnline
                    DeviceFilter.BLOCKED -> s.filterBlocked
                }
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text("$label ($count)") }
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
                    s.macDisabledWarn,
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
            title = { Text(s.confirmBlockTitle) },
            text = { Text(s.confirmBlockMsg(dev.name, dev.mac)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        pendingConfirm = null
                        onToggleBlock(dev, want)
                    }
                ) { Text(s.blockBtn) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text(s.cancelBtn) }
            }
        )
    }
}

// ==================== Tab 3: Wi-Fi Settings ====================

@Composable
private fun WifiSettingsTab(
    s: Strings,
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
        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(s.wifiBasicTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text(s.ssidLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(s.selectChannelHint, style = MaterialTheme.typography.labelMedium)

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
                    Text(s.saveBasicBtn)
                }
            }
        }

        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(s.wifiPassTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = newPass,
                    onValueChange = { newPass = it },
                    label = { Text(s.newPassLabel) },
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
                    Text(s.changePassBtn)
                }
            }
        }
    }

    if (confirmPassDialog) {
        AlertDialog(
            onDismissRequest = { confirmPassDialog = false },
            title = { Text(s.confirmPassTitle) },
            text = { Text(s.confirmPassMsg) },
            confirmButton = {
                Button(onClick = {
                    confirmPassDialog = false
                    onSavePassword(newPass)
                    newPass = ""
                }) { Text(s.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmPassDialog = false }) { Text(s.cancelBtn) }
            }
        )
    }
}