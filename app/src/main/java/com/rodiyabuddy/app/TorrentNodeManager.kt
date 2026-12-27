package com.rodiyabuddy.app

import android.content.Context
import org.libtorrent4j.AlertListener
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.settings_pack
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

class TorrentNodeManager(private val context: Context) {

    private val session = SessionManager()
    private var isNodeRunning = false
    private val torrentsDir = File(context.filesDir, "torrents").apply { if (!exists()) mkdirs() }

    // Download complete hone par book auto-register ya online-read kholne ke liye
    private var onDownloadFinishedCallback: ((fileName: String, infoHash: String, savePath: String) -> Unit)? = null

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(AlertType.TORRENT_FINISHED.swig())

        override fun alert(alert: Alert<*>) {
            if (alert is TorrentFinishedAlert) {
                try {
                    val handle = alert.handle()
                    val name = handle.name()
                    val hash = handle.infoHash().toHex()
                    val savePath = handle.savePath()
                    if (name.isNotBlank()) {
                        onDownloadFinishedCallback?.invoke(name, hash, savePath)
                    }
                } catch (_: Exception) {}
            }
        }
    }

    // 1. Online Node ON — Real DHT + BitTorrent Session Start
    fun startNode(
        onDownloadFinished: ((fileName: String, infoHash: String, savePath: String) -> Unit)? = null,
        onStatus: (String) -> Unit
    ) {
        if (onDownloadFinished != null) {
            onDownloadFinishedCallback = onDownloadFinished
        }
        if (isNodeRunning) {
            onStatus("Online Node: Already Running (DHT Active)")
            return
        }
        Thread {
            try {
                session.addListener(alertListener)
                val sp = SettingsPack().apply {
                    setBoolean(settings_pack.bool_types.enable_dht.swigValue(), true)
                    setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), true)
                    setString(
                        settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
                        "router.bittorrent.com:6881,dht.transmissionbt.com:6881,router.utorrent.com:6881"
                    )
                }
                session.start(SessionParams(sp))
                isNodeRunning = true
                onStatus("Online Node: ON (DHT Active • Seeding Ready)")

                torrentsDir.listFiles { f -> f.extension == "torrent" }?.forEach { tFile ->
                    try {
                        val ti = TorrentInfo(tFile)
                        session.download(ti, File(context.filesDir, "profiles"))
                    } catch (_: Exception) {}
                }
            } catch (e: Exception) {
                isNodeRunning = false
                onStatus("Node Error: ${e.message}")
            }
        }.start()
    }

    // 2. Online Node OFF
    fun stopNode(onStatus: (String) -> Unit) {
        Thread {
            try {
                session.removeListener(alertListener)
                session.stop()
            } catch (_: Exception) {}
            isNodeRunning = false
            onStatus("Online Node: OFF (Stopped)")
        }.start()
    }

    fun isRunning(): Boolean = isNodeRunning

    // 3. Standard BitTorrent v1 .torrent aur Magnet Link banana
    fun createMagnetForFile(bookFile: File, onResult: (magnetUri: String, infoHash: String) -> Unit) {
        Thread {
            try {
                val torrentBytes = buildSingleFileTorrent(bookFile)
                val outTorrent = File(torrentsDir, "${bookFile.nameWithoutExtension}.torrent")
                outTorrent.writeBytes(torrentBytes)

                val ti = TorrentInfo(outTorrent)
                val magnet = ti.makeMagnetUri()
                val hash = ti.infoHash().toHex()

                if (isNodeRunning) {
                    session.download(ti, bookFile.parentFile ?: torrentsDir)
                }
                onResult(magnet, hash)
            } catch (_: Exception) {
                onResult("", "")
            }
        }.start()
    }

    // 4. Doosre Online Nodes se Magnet Link ke zariye Book Download karna
    fun downloadFromMagnet(magnetUri: String, saveDir: File, onStatus: (String) -> Unit) {
        if (!isNodeRunning) {
            onStatus("Pehle Online Node ON karein!")
            return
        }
        Thread {
            try {
                if (!saveDir.exists()) saveDir.mkdirs()
                onStatus("Fetching metadata from DHT Nodes...")
                val data = session.fetchMagnet(magnetUri, 30, saveDir)
                if (data != null && data.isNotEmpty()) {
                    val ti = TorrentInfo.bdecode(data)
                    session.download(ti, saveDir)
                    onStatus("Downloading via DHT Nodes...")
                } else {
                    onStatus("DHT metadata timeout — koi seeder online nahi mila")
                }
            } catch (e: Exception) {
                onStatus("Download Error: ${e.message}")
            }
        }.start()
    }

    // Pure Kotlin single-file BitTorrent v1 Bencode generator
    private fun buildSingleFileTorrent(file: File): ByteArray {
        val pieceLength = 262144 // 256 KB
        val fileBytes = file.readBytes()
        val sha1 = MessageDigest.getInstance("SHA-1")
        val piecesOut = ByteArrayOutputStream()

        var offset = 0
        while (offset < fileBytes.size) {
            val len = minOf(pieceLength, fileBytes.size - offset)
            sha1.reset()
            sha1.update(fileBytes, offset, len)
            piecesOut.write(sha1.digest())
            offset += len
        }
        val piecesBytes = piecesOut.toByteArray()

        val nameBytes = file.name.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()

        fun writeString(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            out.write("${b.size}:".toByteArray(Charsets.UTF_8))
            out.write(b)
        }

        out.write('d'.code)
        writeString("info")
        out.write('d'.code)

        writeString("length")
        out.write("i${fileBytes.size}e".toByteArray(Charsets.UTF_8))

        writeString("name")
        out.write("${nameBytes.size}:".toByteArray(Charsets.UTF_8))
        out.write(nameBytes)

        writeString("piece length")
        out.write("i${pieceLength}e".toByteArray(Charsets.UTF_8))

        writeString("pieces")
        out.write("${piecesBytes.size}:".toByteArray(Charsets.UTF_8))
        out.write(piecesBytes)

        out.write('e'.code)
        out.write('e'.code)
        return out.toByteArray()
    }
}
