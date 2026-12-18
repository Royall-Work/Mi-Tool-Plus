package com.maheshtechnicals.mitoolplus.royall.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.size
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.security.SecureRandom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.maheshtechnicals.mitoolplus.royall.adb.RoyallAdbConnectionManager
import com.maheshtechnicals.mitoolplus.royall.adb.RoyallAdbEndpoint
import com.maheshtechnicals.mitoolplus.royall.adb.RoyallAdbEndpointType
import com.maheshtechnicals.mitoolplus.royall.adb.RoyallAdbMdnsDiscovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

private data class DiagnosticCommand(
    val title: String,
    val command: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

private val diagnosticCommands = listOf(
    DiagnosticCommand("Device model", "getprop ro.product.model", Icons.Rounded.Devices),
    DiagnosticCommand("Android version", "getprop ro.build.version.release", Icons.Rounded.Code),
    DiagnosticCommand("Battery status", "dumpsys battery", Icons.Rounded.BatteryFull)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoyallAdbScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { RoyallAdbConnectionManager.getInstance(context) }

    var host by rememberSaveable { mutableStateOf("") }
    var pairingPort by rememberSaveable { mutableStateOf("") }
    var connectPort by rememberSaveable { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var legacyPort by rememberSaveable { mutableStateOf("5555") }
    var status by rememberSaveable { mutableStateOf("Ready. Connect a device over the same Wi-Fi network.") }
    var output by rememberSaveable { mutableStateOf("No diagnostic command has been run yet.") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(manager.connected()) }
    var pendingNetworkAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var qrServiceName by remember { mutableStateOf("") }
    var qrPassword by remember { mutableStateOf("") }
    var pendingQrConnectHost by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val pairingEndpoints = remember { mutableStateListOf<RoyallAdbEndpoint>() }
    val connectEndpoints = remember { mutableStateListOf<RoyallAdbEndpoint>() }

    val discovery = remember(context) {
        RoyallAdbMdnsDiscovery(context, object : RoyallAdbMdnsDiscovery.Listener {
            override fun onEndpointFound(endpoint: RoyallAdbEndpoint) {
                val destination =
                    if (endpoint.type == RoyallAdbEndpointType.PAIRING) pairingEndpoints else connectEndpoints
                destination.removeAll { it.id == endpoint.id }
                destination.add(endpoint)

                if (endpoint.type == RoyallAdbEndpointType.PAIRING &&
                    qrServiceName.isNotBlank() && endpoint.serviceName == qrServiceName && !busy
                ) {
                    val address = endpoint.host
                    val port = endpoint.port
                    val secret = qrPassword
                    qrServiceName = ""
                    scope.launch {
                        busy = true
                        status = "QR device found. Pairing with " + address + "…"
                        try {
                            status = manager.pairWireless(address, port, secret)
                            host = address
                            pendingQrConnectHost = address
                            val connectEndpoint = connectEndpoints.firstOrNull { it.host == address }
                            if (connectEndpoint != null) {
                                status = manager.connectToDevice(address, connectEndpoint.port)
                                connectPort = connectEndpoint.port.toString()
                                connected = manager.connected()
                                pendingQrConnectHost = ""
                            } else {
                                status = "Paired. Waiting for the Wireless Debugging connection service…"
                            }
                        } catch (error: Exception) {
                            status = error.message ?: "QR pairing failed."
                        } finally {
                            qrPassword = ""
                            busy = false
                        }
                    }
                }

                if (endpoint.type == RoyallAdbEndpointType.CONNECT &&
                    pendingQrConnectHost.isNotBlank() && endpoint.host == pendingQrConnectHost && !busy
                ) {
                    val address = endpoint.host
                    val port = endpoint.port
                    scope.launch {
                        busy = true
                        status = "Pairing complete. Connecting to " + address + "…"
                        try {
                            status = manager.connectToDevice(address, port)
                            connected = manager.connected()
                            connectPort = port.toString()
                            pendingQrConnectHost = ""
                        } catch (error: Exception) {
                            status = error.message ?: "Automatic connection failed."
                        } finally {
                            busy = false
                        }
                    }
                }

                if (endpoint.type == RoyallAdbEndpointType.PAIRING && pairingPort.isBlank()) {
                    host = endpoint.host
                    pairingPort = endpoint.port.toString()
                }
                if (endpoint.type == RoyallAdbEndpointType.CONNECT && connectPort.isBlank()) {
                    host = endpoint.host
                    connectPort = endpoint.port.toString()
                }
            }

            override fun onEndpointLost(endpoint: RoyallAdbEndpoint) {
                val destination =
                    if (endpoint.type == RoyallAdbEndpointType.PAIRING) pairingEndpoints else connectEndpoints
                destination.removeAll { it.id == endpoint.id }
            }

            override fun onDiscoveryError(message: String) {
                status = message
            }
        })
    }

    DisposableEffect(discovery) {
        onDispose { discovery.stop() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingNetworkAction
        pendingNetworkAction = null
        if (granted) {
            action?.invoke()
        } else {
            status = "Local network permission is required to discover or connect to LAN ADB devices."
        }
    }

    fun withLocalNetworkPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNetworkAction = action
            permissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
        } else {
            action()
        }
    }

    fun generateQrPairing() {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val random = SecureRandom()
        fun token(length: Int) = buildString {
            repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
        val service = "studio-" + token(10)
        val password = token(10)
        val payload = "WIFI:T:ADB;S:" + service + ";P:" + password + ";;"
        try {
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 600, 600)
            val bitmap = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
            for (y in 0 until 600) {
                for (x in 0 until 600) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                }
            }
            qrServiceName = service
            qrPassword = password
            qrBitmap = bitmap
            pendingQrConnectHost = ""
            pairingEndpoints.clear()
            connectEndpoints.clear()
            status = "QR ready. Scan it using the target phone's Wireless Debugging pairing screen."
            withLocalNetworkPermission {
                discovery.stop()
                discovery.start()
            }
        } catch (error: Exception) {
            status = error.message ?: "Could not generate the pairing QR code."
        }
    }

    fun runOperation(message: String, operation: suspend () -> String) {
        if (busy) return
        scope.launch {
            busy = true
            status = message
            try {
                status = operation()
                connected = manager.connected()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = error.message ?: "ADB operation failed."
                connected = manager.connected()
            } finally {
                busy = false
            }
        }
    }

    fun startDiscovery() {
        withLocalNetworkPermission {
            pairingEndpoints.clear()
            connectEndpoints.clear()
            status = "Searching for Wireless Debugging services on this Wi-Fi network…"
            discovery.start()
        }
    }

    fun pairDevice() {
        val port = pairingPort.toIntOrNull()
        if (host.isBlank() || port == null) {
            status = "Enter a device address and pairing port, or select a discovered pairing service."
            return
        }
        if (!pairingCode.matches(Regex("\\d{6}"))) {
            status = "Enter the six-digit code shown by the target phone."
            return
        }
        val address = host.trim()
        val code = pairingCode
        withLocalNetworkPermission {
            runOperation("Pairing with " + address + "…") {
                try {
                    manager.pairWireless(address, port, code)
                } finally {
                    pairingCode = ""
                }
            }
        }
    }

    fun connectWireless() {
        val port = connectPort.toIntOrNull()
        if (host.isBlank() || port == null) {
            status = "Enter the device address and Wireless Debugging connect port."
            return
        }
        withLocalNetworkPermission {
            runOperation("Connecting to Wireless Debugging…") {
                manager.connectToDevice(host, port)
            }
        }
    }

    fun connectLegacyTcp() {
        val port = legacyPort.toIntOrNull()
        if (host.isBlank() || port == null) {
            status = "Enter the device address and TCP/IP ADB port."
            return
        }
        withLocalNetworkPermission {
            runOperation("Connecting to legacy TCP/IP ADB…") {
                manager.connectToDevice(host, port)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Royall ADB & Fastboot Tools", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Network ADB integration",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (connected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            if (connected) "Connected" else "Offline",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (connected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            )
        }
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("  Android Wireless Debugging", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "For Android 11+. Enable Developer options → Wireless debugging on the target phone. Pairing and connection use the ADB TLS pairing protocol.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = ::generateQrPairing,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                        Text(" Generate QR for target phone")
                    }
                    qrBitmap?.let { bitmap ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                color = androidx.compose.ui.graphics.Color.White,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(8.dp)
                            ) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Android Wireless Debugging pairing QR code",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.padding(10.dp).size(220.dp)
                                )
                            }
                            Text(
                                "On the target phone: Wireless debugging → Pair device with QR code, then scan this code.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                }.onFailure {
                                    status = "Could not open Developer options settings."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.DeveloperMode, contentDescription = null)
                            Text(" Settings")
                        }
                        Button(
                            onClick = ::startDiscovery,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                            Text(" Discover LAN")
                        }
                    }

                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Device IP address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pairingPort,
                            onValueChange = { pairingPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("Pairing port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = connectPort,
                            onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("Connect port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = pairingCode,
                        onValueChange = { pairingCode = it.filter(Char::isDigit).take(6) },
                        label = { Text("Six-digit pairing code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = ::pairDevice,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Pair device")
                        }
                        Button(
                            onClick = ::connectWireless,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null)
                            Text(" Connect")
                        }
                    }
                }
            }

            if (pairingEndpoints.isNotEmpty() || connectEndpoints.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("  Discovered Wireless Debugging services", style = MaterialTheme.typography.titleSmall)
                        }
                        pairingEndpoints.forEach { endpoint ->
                            EndpointRow(
                                endpoint = endpoint,
                                label = "Pair",
                                onSelect = {
                                    host = endpoint.host
                                    pairingPort = endpoint.port.toString()
                                }
                            )
                        }
                        connectEndpoints.forEach { endpoint ->
                            EndpointRow(
                                endpoint = endpoint,
                                label = "Connect",
                                onSelect = {
                                    host = endpoint.host
                                    connectPort = endpoint.port.toString()
                                }
                            )
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Router, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("  Legacy ADB over TCP/IP", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Connects to an already-enabled ADB TCP listener (commonly port 5555). This does not turn TCP/IP mode on automatically. Legacy TCP can be unencrypted; use only on a trusted LAN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = legacyPort,
                            onValueChange = { legacyPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("TCP/IP port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = ::connectLegacyTcp,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Connect TCP/IP")
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("  Connection tests", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Read-only commands to verify the ADB session. App management will be added on this same connection layer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    diagnosticCommands.forEach { command ->
                        OutlinedButton(
                            onClick = {
                                runOperation("Running " + command.title + "…") {
                                    val result = manager.executeShellCommand(command.command)
                                    output = result
                                    "Completed: " + command.title
                                }
                            },
                            enabled = connected && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(command.icon, contentDescription = null)
                            Text("  " + command.title)
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        SelectionContainer {
                            Text(
                                output,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runOperation("Disconnecting…") {
                                    manager.disconnectSession()
                                    "ADB connection disconnected."
                                }
                            },
                            enabled = connected && !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Disconnect")
                        }
                        TextButton(
                            onClick = {
                                connected = manager.connected()
                                status = if (connected) "ADB session is connected." else "No active ADB session."
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Text(" Refresh")
                        }
                    }
                }
            }

            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator()
                }
            }

            Text(
                status,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun EndpointRow(
    endpoint: RoyallAdbEndpoint,
    label: String,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                (if (endpoint.isThisDevice) "This device" else "Other device") + " · " + label,
                style = MaterialTheme.typography.labelMedium
            )
            Text(
                endpoint.host + ":" + endpoint.port,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onSelect) { Text("Use") }
    }
}

