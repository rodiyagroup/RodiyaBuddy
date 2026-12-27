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
import java.io.OutputStreamWriter
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID

class P2PSyncManager(private val context: Context) {

    companion object {
        const val SERVICE_TYPE = "_rodiyabuddy._tcp."
        const val SERVICE_NAME = "RodiyaBuddyPeer"
        const val WIFI_PORT = 45890
        val BT_UUID: UUID = UUID.fromString("8a9e2b4c-6d3f-4e1a-9b7c-1234567890ab")
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var serverSocket: ServerSocket? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isWifiListening = false
    private var isBtListening = false

    val discoveredPeers = mutableListOf<Pair<String, String>>() // Pair(name, hostIP)

    // --- SHA-256 Hash for Moderation & Integrity ---
    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // --- Payload Builder ---
    fun buildBookPayload(
        senderName: String,
        fileName: String,
        pillar: String,
        content: String,
        senderXp: Int
    ): String {
        val hash = sha256(content)
        return JSONObject().apply {
            put("type", "BOOK_TRANSFER")
            put("senderName", senderName)
            put("senderXp", senderXp)
            put("fileName", fileName)
            put("pillar", pillar)
            put("contentHash", hash)
            put("content", content)
        }.toString()
    }

    // --- 1. Local Wi-Fi / Hotspot Server (Receive + NSD Broadcast) ---
    fun startWifiReceiver(onBookReceived: (JSONObject) -> Unit, onStatus: (String) -> Unit) {
        if (isWifiListening) return
        isWifiListening = true

        Thread {
            try {
                serverSocket = ServerSocket(WIFI_PORT)
                registerNsdService(WIFI_PORT)
                onStatus("Wi-Fi Receiver Active (Port $WIFI_PORT)")

                while (isWifiListening) {
                    val client = serverSocket?.accept() ?: break
                    handleIncomingSocket(client, onBookReceived)
                }
            } catch (e: Exception) {
                if (isWifiListening) onStatus("Wi-Fi Receiver Error: ${e.message}")
            }
        }.start()
    }

    private fun handleIncomingSocket(socket: Socket, onBookReceived: (JSONObject) -> Unit) {
        Thread {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val line = reader.readLine()
                if (!line.isNullOrBlank()) {
                    val json = JSONObject(line)
                    onBookReceived(json)
                }
                socket.close()
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun registerNsdService(port: Int) {
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = SERVICE_NAME
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        try {
            nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (_: Exception) {
        }
    }

    // --- Local Wi-Fi Peer Discovery ---
    fun startWifiDiscovery(onPeerFound: (name: String, host: String) -> Unit) {
        discoveredPeers.clear()
        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("rodiyabuddy")) {
                    nsdManager?.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress ?: return
                            val pair = Pair(info.serviceName, host)
                            if (discoveredPeers.none { it.second == host }) {
                                discoveredPeers.add(pair)
                                onPeerFound(info.serviceName, host)
                            }
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        try {
            nsdManager?.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (_: Exception) {
        }
    }

    // --- Send Book over Local Wi-Fi / Hotspot ---
    fun sendOverWifi(hostIp: String, payloadJson: String, onResult: (Boolean, String) -> Unit) {
        Thread {
            try {
                val socket = Socket(hostIp, WIFI_PORT)
                val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
                writer.write(payloadJson + "\n")
                writer.flush()
                writer.close()
                socket.close()
                onResult(true, "Sent successfully to $hostIp")
            } catch (e: Exception) {
                onResult(false, "Send failed: ${e.message}")
            }
        }.start()
    }

    // --- 2. Bluetooth Offline Receiver (RFCOMM) ---
    @SuppressLint("MissingPermission")
    fun startBluetoothReceiver(onBookReceived: (JSONObject) -> Unit, onStatus: (String) -> Unit) {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: run {
            onStatus("Bluetooth not available")
            return
        }
        if (!adapter.isEnabled) {
            onStatus("Please turn ON Bluetooth first")
            return
        }
        if (isBtListening) return
        isBtListening = true

        Thread {
            try {
                btServerSocket = adapter.listenUsingRfcommWithServiceRecord("RodiyaBuddyBT", BT_UUID)
                onStatus("Bluetooth Receiver Active")
                while (isBtListening) {
                    val socket: BluetoothSocket = btServerSocket?.accept() ?: break
                    val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                    val line = reader.readLine()
                    if (!line.isNullOrBlank()) {
                        onBookReceived(JSONObject(line))
                    }
                    socket.close()
                }
            } catch (e: Exception) {
                if (isBtListening) onStatus("Bluetooth Error: ${e.message}")
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    fun getPairedBluetoothDevices(): List<BluetoothDevice> {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
        return if (adapter.isEnabled) adapter.bondedDevices.toList() else emptyList()
    }

    @SuppressLint("MissingPermission")
    fun sendOverBluetooth(device: BluetoothDevice, payloadJson: String, onResult: (Boolean, String) -> Unit) {
        Thread {
            try {
                val socket = device.createRfcommSocketToServiceRecord(BT_UUID)
                socket.connect()
                val writer = OutputStreamWriter(socket.outputStream, Charsets.UTF_8)
                writer.write(payloadJson + "\n")
                writer.flush()
                writer.close()
                socket.close()
                onResult(true, "Sent via Bluetooth to ${device.name}")
            } catch (e: Exception) {
                onResult(false, "Bluetooth send failed: ${e.message}")
            }
        }.start()
    }

    fun stopAll() {
        isWifiListening = false
        isBtListening = false
        try { serverSocket?.close() } catch (_: Exception) {}
        try { btServerSocket?.close() } catch (_: Exception) {}
        try { registrationListener?.let { nsdManager?.unregisterService(it) } } catch (_: Exception) {}
        try { discoveryListener?.let { nsdManager?.stopServiceDiscovery(it) } } catch (_: Exception) {}
    }
}
