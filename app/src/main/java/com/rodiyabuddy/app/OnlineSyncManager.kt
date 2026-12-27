package com.rodiyabuddy.app

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class OnlineBookEntry(
    val id: String,
    val title: String,
    val pillar: String,
    val fileName: String,
    val rawUrl: String,
    val contentHash: String,
    val status: String,        // "approved", "pending", "rejected"
    val authorKey: String,
    val submittedAt: Long,     // epoch millis
    val senderXp: Int
)

object OnlineSyncManager {

    // Apne GitHub repo details yahan set karein (e.g. "user_name/RodiyaBuddy")
    const val REPO_OWNER_AND_NAME = "rodiyagroup/RodiyaBuddy"
    const val INDEX_PATH = "index.json"
    private const val AUTO_APPROVE_MS = 72L * 60L * 60L * 1000L // 72 hours

    fun getAdminToken(context: Context): String {
        return context.getSharedPreferences("RodiyaAdmin", Context.MODE_PRIVATE)
            .getString("gh_token", "")?.trim() ?: ""
    }

    /**
     * GitHub se public index.json fetch karta hai (bina token ke bhi kaam karta hai).
     * Returns: Pair(rawJsonObject, shaForAdminEdit)
     */
    fun fetchIndex(
        onResult: (ok: Boolean, json: JSONObject?, sha: String, error: String) -> Unit
    ) {
        Thread {
            try {
                val url = URL("https://api.github.com/repos/$REPO_OWNER_AND_NAME/contents/$INDEX_PATH")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 10000
                    readTimeout = 10000
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    onResult(false, null, "", "HTTP $code: index.json nahi mila")
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val meta = JSONObject(body)
                val sha = meta.optString("sha", "")
                val encodedContent = meta.optString("content", "").replace("\n", "")
                val decoded = String(Base64.decode(encodedContent, Base64.DEFAULT), Charsets.UTF_8)
                onResult(true, JSONObject(decoded), sha, "")
            } catch (e: Exception) {
                onResult(false, null, "", e.message ?: "Network error")
            }
        }.start()
    }

    /**
     * index.json se books list nikalta hai aur 72-hour auto-approve check lagata hai.
     */
    fun parseBooks(indexJson: JSONObject): List<OnlineBookEntry> {
        val list = mutableListOf<OnlineBookEntry>()
        val blocked = mutableSetOf<String>()
        val banned = mutableSetOf<String>()

        indexJson.optJSONArray("blockedHashes")?.let { arr ->
            for (i in 0 until arr.length()) blocked.add(arr.getString(i))
        }
        indexJson.optJSONArray("bannedKeys")?.let { arr ->
            for (i in 0 until arr.length()) banned.add(arr.getString(i))
        }

        val now = System.currentTimeMillis()
        val booksArr = indexJson.optJSONArray("books") ?: JSONArray()
        for (i in 0 until booksArr.length()) {
            val obj = booksArr.getJSONObject(i)
            val hash = obj.optString("contentHash", "")
            val authorKey = obj.optString("authorKey", "")
            if (blocked.contains(hash) || banned.contains(authorKey)) continue

            val rawStatus = obj.optString("status", "pending")
            val submittedAt = obj.optLong("submittedAt", 0L)
            val senderXp = obj.optInt("senderXp", 0)

            // 72-hour auto-approve fallback for Level 2+ (500+ XP) users
            val effectiveStatus = if (
                rawStatus == "pending" &&
                senderXp >= 500 &&
                submittedAt > 0L &&
                (now - submittedAt) >= AUTO_APPROVE_MS
            ) {
                "approved"
            } else {
                rawStatus
            }

            list.add(
                OnlineBookEntry(
                    id = obj.optString("id", hash.take(8)),
                    title = obj.optString("title", "Untitled"),
                    pillar = obj.optString("pillar", "General"),
                    fileName = obj.optString("fileName", "book.txt"),
                    rawUrl = obj.optString("rawUrl", ""),
                    contentHash = hash,
                    status = effectiveStatus,
                    authorKey = authorKey,
                    submittedAt = submittedAt,
                    senderXp = senderXp
                )
            )
        }
        return list
    }

    /**
     * Kisi bhi public rawUrl se book ka text download karta hai.
     */
    fun downloadBookText(
        rawUrl: String,
        onResult: (ok: Boolean, content: String, error: String) -> Unit
    ) {
        Thread {
            try {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 15000
                }
                if (conn.responseCode !in 200..299) {
                    onResult(false, "", "HTTP ${conn.responseCode}")
                    return@Thread
                }
                val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                onResult(true, text, "")
            } catch (e: Exception) {
                onResult(false, "", e.message ?: "Download error")
            }
        }.start()
    }

    /**
     * ADMIN ONLY: Local GitHub Fine-Grained Token se seedha app ke andar se
     * index.json update karta hai (Approve / Reject / Block Hash / Ban User).
     */
    fun updateIndexOnGitHub(
        context: Context,
        updatedJson: JSONObject,
        currentSha: String,
        commitMessage: String,
        onResult: (ok: Boolean, msg: String) -> Unit
    ) {
        val token = getAdminToken(context)
        if (token.isEmpty()) {
            onResult(false, "Admin token missing! Profiles -> Admin Mode mein token save karein.")
            return
        }

        Thread {
            try {
                val encoded = Base64.encodeToString(
                    updatedJson.toString(2).toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP
                )
                val payload = JSONObject().apply {
                    put("message", commitMessage)
                    put("content", encoded)
                    put("sha", currentSha)
                }

                val url = URL("https://api.github.com/repos/$REPO_OWNER_AND_NAME/contents/$INDEX_PATH")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "PUT"
                    doOutput = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 10000
                    readTimeout = 15000
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code in 200..299) {
                    onResult(true, "GitHub index.json updated!")
                } else {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    onResult(false, "HTTP $code: $err")
                }
            } catch (e: Exception) {
                onResult(false, e.message ?: "Update failed")
            }
        }.start()
    }
}
