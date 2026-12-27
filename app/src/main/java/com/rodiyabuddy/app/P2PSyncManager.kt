package com.rodiyabuddy.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID

data class NearbyPeer(
    val id: String,
    val displayName: String,
    val level: Int,
    val xp: Int,
    val hostIp: String,
    val port: Int = 8988
)

class P2PSyncManager(private val context: Context) {

    private val PORT = 8988
    private val SERVICE_TYPE = "_rodiyabuddy._tcp."
    private val BT_UUID: UUID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66")

    private var serverSocket: ServerSocket? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var isWifiRunning = false
    private var isBtRunning = false

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun sha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun buildBookPayload(
        senderName: String,
        fileName: String,
        pillar: String,
        content: String,
        senderXp: Int,
        bookLevel: Int = 1
    ): JSONObject {
        return JSONObject().apply {
            put("senderName", senderName)
            put("fileName", fileName)
            put("pillar", pillar)
            put("content", content)
            put("contentHash", sha256(content))
            put("senderXp", senderXp)
            put("bookLevel", bookLevel.coerceIn(1, 12))
        }
    }

    // ================= WI-FI / HOTSPOT RECEIVER + SHOW/HIDE BROADCAST =================
    fun goOnlineWifi(
        profile: UserProfile,
        onReceiveBook: (JSONObject) -> Unit,
        onPeerFound: (NearbyPeer) -> Unit,
        onStatus: (String) -> Unit
    ) {
        if (isWifiRunning) {
            onStatus("Local Wi-Fi: Already ON")
            return
        }
        isWifiRunning = true

        Thread {
            try {
                serverSocket = ServerSocket(PORT)
                val visText = if (profile.isVisibleLocally) "visible nearby" else "hidden locally"
                onStatus("Local Wi-Fi: ON • ${profile.name} ($visText)")
                while (isWifiRunning) {
                    val client = serverSocket?.accept() ?: break
                    handleIncomingSocket(client, onReceiveBook)
                }
            } catch (e: Exception) {
                if (isWifiRunning) onStatus("Wi-Fi error: ${e.message}")
            }
        }.start()

        val safeName = profile.name.replace("_", "-").replace(" ", "-")
        val serviceName = "RB_${safeName}_L${profile.level}_${profile.xp}"

        if (profile.isVisibleLocally) {
            val info = NsdServiceInfo().apply {
                this.serviceName = serviceName
                this.serviceType = SERVICE_TYPE
                this.port = PORT
            }
            registrationListener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {}
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(arg0: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
            try {
                nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener)
            } catch (_: Exception) {}
        }

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_rodiyabuddy") && service.serviceName != serviceName) {
                    try {
                        nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                val host = resolved.host?.hostAddress ?: return
                                val peer = parsePeerName(resolved.serviceName, host, resolved.port)
                                onPeerFound(peer)
                            }
                        })
                    } catch (_: Exception) {}
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (_: Exception) {}
    }

    private fun parsePeerName(rawName: String, ip: String, port: Int): NearbyPeer {
        return try {
            val parts = rawName.split("_")
            if (parts.size >= 4 && parts[0] == "RB") {
                val name = parts[1].replace("-", " ")
                val lvl = parts[2].removePrefix("L").toIntOrNull() ?: 1
                val xp = parts[3].toIntOrNull() ?: 0
                NearbyPeer(id = ip, displayName = name, level = lvl, xp = xp, hostIp = ip, port = port)
            } else {
                NearbyPeer(id = ip, displayName = rawName, level = 1, xp = 0, hostIp = ip, port = port)
            }
        } catch (_: Exception) {
            NearbyPeer(id = ip, displayName = "Reader", level = 1, xp = 0, hostIp = ip, port = port)
        }
    }

    private fun handleIncomingSocket(socket: Socket, onReceiveBook: (JSONObject) -> Unit) {
        Thread {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val line = reader.readLine()
                if (!line.isNullOrBlank()) {
                    onReceiveBook(JSONObject(line))
                }
                socket.close()
            } catch (_: Exception) {}
        }.start()
    }

    fun sendToPeer(peer: NearbyPeer, payload: JSONObject, onResult: (Boolean, String) -> Unit) {
        Thread {
            try {
                val socket = Socket(peer.hostIp, peer.port)
                val writer = PrintWriter(socket.getOutputStream(), true)
                writer.println(payload.toString())
                writer.flush()
                socket.close()
                onResult(true, "Sent to ${peer.displayName}!")
            } catch (e: Exception) {
                onResult(false, "Wi-Fi send failed: receiver ON karein")
            }
        }.start()
    }

    // ================= BLUETOOTH =================
    @SuppressLint("MissingPermission")
    fun startBluetoothReceiver(onReceiveBook: (JSONObject) -> Unit, onStatus: (String) -> Unit) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            onStatus("Bluetooth ON karein pehle!")
            return
        }
        if (isBtRunning) {
            onStatus("Bluetooth Receiver: Already ON")
            return
        }
        isBtRunning = true
        Thread {
            try {
                btServerSocket = adapter.listenUsingRfcommWithServiceRecord("RodiyaBuddyBT", BT_UUID)
                onStatus("Bluetooth Receiver: ON (Ready)")
                while (isBtRunning) {
                    val socket = btServerSocket?.accept() ?: break
                    val reader = BufferedReader(InputStreamReader(socket.inputStream))
                    val line = reader.readLine()
                    if (!line.isNullOrBlank()) {
                        onReceiveBook(JSONObject(line))
                    }
                    try { socket.close() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                if (isBtRunning) onStatus("Bluetooth Receiver: Stopped")
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    fun getPairedBluetoothDevices(): List<BluetoothDevice> {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return adapter.bondedDevices?.toList() ?: emptyList()
    }

    @SuppressLint("MissingPermission")
    fun sendOverBluetooth(device: BluetoothDevice, payload: JSONObject, onResult: (Boolean, String) -> Unit) {
        Thread {
            var socket: BluetoothSocket? = null
            var reported = false
            try {
                socket = device.createRfcommSocketToServiceRecord(BT_UUID)
                socket.connect()
                val writer = PrintWriter(socket.outputStream, true)
                writer.println(payload.toString())
                writer.flush()
                try { socket.close() } catch (_: Exception) {}
                reported = true
                onResult(true, "Sent via Bluetooth to ${device.name ?: "device"}!")
            } catch (_: Exception) {
                try { socket?.close() } catch (_: Exception) {}
                if (!reported) {
                    reported = true
                    onResult(false, "Receiver device par RodiyaBuddy BT ON karein")
                }
            }
        }.start()
    }

    // ================= STOP ALL =================
    fun stopAll() {
        isWifiRunning = false
        isBtRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}
        try { btServerSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        btServerSocket = null
        try {
            registrationListener?.let { nsdManager.unregisterService(it) }
        } catch (_: Exception) {}
        try {
            discoveryListener?.let { nsdManager.stopServiceDiscovery(it) }
        } catch (_: Exception) {}
        registrationListener = null
        discoveryListener = null
    }
}
