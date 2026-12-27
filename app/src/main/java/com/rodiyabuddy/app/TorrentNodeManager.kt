package com.rodiyabuddy.app

import android.content.Context
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.swig.create_torrent
import org.libtorrent4j.swig.file_storage
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack
import java.io.File

class TorrentNodeManager(private val context: Context) {

    private val session = SessionManager()
    private var isNodeRunning = false
    private val torrentsDir = File(context.filesDir, "torrents").apply { if (!exists()) mkdirs() }

    // 1. Online Node ON — Real DHT + BitTorrent Session Start
    fun startNode(onStatus: (String) -> Unit) {
        if (isNodeRunning) {
            onStatus("Online Node: Already Running (DHT Active)")
            return
        }
        Thread {
            try {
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

                // Pehle se bane hue saare .torrent files ko automatically seed par lagayein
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

    // 2. Online Node OFF — Band karna (Zero background data)
    fun stopNode(onStatus: (String) -> Unit) {
        Thread {
            try {
                session.stop()
            } catch (_: Exception) {}
            isNodeRunning = false
            onStatus("Online Node: OFF (Stopped)")
        }.start()
    }

    fun isRunning(): Boolean = isNodeRunning

    // 3. Kisi local book file ka asli Magnet Link aur .torrent banana (GitHub par file nahi, sirf ye link jayega)
    fun createMagnetForFile(bookFile: File, onResult: (magnetUri: String, infoHash: String) -> Unit) {
        Thread {
            try {
                val fs = file_storage()
                libtorrent.add_files(fs, bookFile.absolutePath)
                val ct = create_torrent(fs)
                libtorrent.set_piece_hashes(ct, bookFile.parent ?: bookFile.absolutePath)

                val entry = ct.generate()
                val torrentBytes = libtorrent.bencode(entry)
                val outTorrent = File(torrentsDir, "${bookFile.nameWithoutExtension}.torrent")
                outTorrent.writeBytes(torrentBytes.let { vec ->
                    ByteArray(vec.size().toInt()) { i -> vec.get(i) }
                })

                val ti = TorrentInfo(outTorrent)
                val magnet = ti.makeMagnetUri()
                val hash = ti.infoHash().toHex()

                // Banane ke turant baad seeding start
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
                session.download(magnetUri, saveDir)
                onStatus("Downloading via DHT Nodes...")
            } catch (e: Exception) {
                onStatus("Download Error: ${e.message}")
            }
        }.start()
    }
}
