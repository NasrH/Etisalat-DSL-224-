package com.example.routercontrol

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import java.util.concurrent.TimeUnit

data class Device(
    val name: String,
    val ip: String,
    val mac: String,
    val onlineNow: Boolean = false,
    val blocked: Boolean = false
)

private data class AclState(
    val mode: Int,
    val totalNum: Int,
    val macs: Set<String>
)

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
            throw IllegalStateException("Session expired, please login again")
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

    fun getDevices(): List<Device> {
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
                name = when {
                    rate != null -> "$name ($rate Mbps)"
                    isExpired -> "$name (Expired)"
                    else -> name
                },
                ip = ip,
                mac = mac,
                onlineNow = rate != null,
                blocked = isBlocked(mac)
            )
        }

        onlineRates.forEach { (mac, rate) ->
            if (mac !in byMac) {
                byMac[mac] = Device(
                    name = "Static Device ($rate Mbps)",
                    ip = "Static IP",
                    mac = mac,
                    onlineNow = true,
                    blocked = isBlocked(mac)
                )
            }
        }

        return byMac.values.sortedWith(
            compareByDescending<Device> { it.onlineNow }
                .thenBy { it.name.contains("(Expired)") }
        )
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { RouterScreen() } }
    }
}

@Composable
fun RouterScreen() {
    val client = remember { RouterClient() }
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("admin") }
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf(listOf<Device>()) }

    Column(
        Modifier.padding(16.dp).fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Nasr's home router", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !loading,
            onClick = {
                scope.launch {
                    loading = true
                    status = try {
                        withContext(Dispatchers.IO) {
                            if (client.login(user, pass)) {
                                devices = client.getDevices()
                                val onlineCount = devices.count { it.onlineNow }
                                "Online: $onlineCount | Total: ${devices.size}"
                            } else {
                                "Login failed"
                            }
                        }
                    } catch (e: Exception) {
                        "Error: ${e.message}"
                    } finally {
                        loading = false
                    }
                }
            }
        ) {
            Text(if (loading) "Loading..." else "Login & Refresh")
        }

        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium)

        HorizontalDivider()

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(devices, key = { it.mac }) { d ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (d.onlineNow) "● ${d.name}" else d.name,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text("${d.ip}  |  ${d.mac}", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = d.blocked,
                        onCheckedChange = { want ->
                            scope.launch {
                                try {
                                    val ok = withContext(Dispatchers.IO) {
                                        client.setBlocked(d.mac, want)
                                    }
                                    if (ok) {
                                        devices = devices.map {
                                            if (it.mac == d.mac) it.copy(blocked = want) else it
                                        }
                                        status = if (want) "Blocked: ${d.name}" else "Allowed: ${d.name}"
                                    } else {
                                        status = "Failed for ${d.mac}"
                                    }
                                } catch (e: Exception) {
                                    status = "Error: ${e.message}"
                                }
                            }
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (d.blocked) "Blocked" else "Allowed", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
            }
        }
    }
}