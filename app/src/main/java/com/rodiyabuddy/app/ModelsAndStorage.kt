package com.rodiyabuddy.app

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class UserProfile(
    val id: String,
    var name: String,
    var xp: Int = 0,
    var streakDays: Int = 0,
    var lastReadDate: String = "",
    var lastWpm: Int = 0,
    var minutesToday: Int = 0,
    var dob: String = "",
    var userClass: String = "",
    var mobile: String = "",
    var isSetupDone: Boolean = false,
    var isNodeActive: Boolean = false,
    var nodePoints: Int = 0,
    var nodeMinutesToday: Int = 0,
    var nodeLastStartTime: Long = 0L,
    var isVisibleLocally: Boolean = true
) {
    // 1 se 12 tak capped level (har 500 XP par 1 level)
    val level: Int get() = ((xp / 500) + 1).coerceIn(1, 12)
    val xpInLevel: Int get() = if (level >= 12) 500 else (xp % 500)
    val isVerifiedContributor: Boolean get() = xp >= 500
    val hasDiamondBadge: Boolean get() = nodeMinutesToday >= 60
}

data class BookMeta(
    val fileName: String,
    val title: String,
    val pillar: String,
    val contentHash: String,
    val status: String = "approved", // "approved", "pending", "local"
    var ratingSum: Int = 0,
    var ratingCount: Int = 0,
    val bookLevel: Int = 1 // 1 to 12
) {
    val safeLevel: Int get() = bookLevel.coerceIn(1, 12)
    val averageRating: Float get() = if (ratingCount > 0) ratingSum.toFloat() / ratingCount else 0f
}

class StorageManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("RodiyaBuddyPrefs", Context.MODE_PRIVATE)
    private val profilesRoot = File(context.filesDir, "profiles").apply { if (!exists()) mkdirs() }

    // ================= THEME & FONT =================
    fun getThemeIndex(): Int = prefs.getInt("theme_index", 0)
    fun setThemeIndex(idx: Int) = prefs.edit().putInt("theme_index", idx).apply()

    fun getFontSize(): Float = prefs.getFloat("font_size", 16f)
    fun setFontSize(size: Float) = prefs.edit().putFloat("font_size", size).apply()

    // ================= BLOCKED HASHES =================
    fun getBlockedHashes(): Set<String> = prefs.getStringSet("blocked_hashes", emptySet()) ?: emptySet()
    fun addBlockedHash(hash: String) {
        val set = getBlockedHashes().toMutableSet()
        set.add(hash)
        prefs.edit().putStringSet("blocked_hashes", set).apply()
    }

    // ================= PROFILES =================
    fun getProfiles(): List<UserProfile> {
        val raw = prefs.getString("profiles_json", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<UserProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                UserProfile(
                    id = o.getString("id"),
                    name = o.optString("name", "Reader"),
                    xp = o.optInt("xp", 0),
                    streakDays = o.optInt("streakDays", 0),
                    lastReadDate = o.optString("lastReadDate", ""),
                    lastWpm = o.optInt("lastWpm", 0),
                    minutesToday = o.optInt("minutesToday", 0),
                    dob = o.optString("dob", ""),
                    userClass = o.optString("userClass", ""),
                    mobile = o.optString("mobile", ""),
                    isSetupDone = o.optBoolean("isSetupDone", true),
                    isNodeActive = o.optBoolean("isNodeActive", false),
                    nodePoints = o.optInt("nodePoints", 0),
                    nodeMinutesToday = o.optInt("nodeMinutesToday", 0),
                    nodeLastStartTime = o.optLong("nodeLastStartTime", 0L),
                    isVisibleLocally = o.optBoolean("isVisibleLocally", true)
                )
            )
        }
        return list
    }

    private fun saveProfiles(list: List<UserProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("xp", p.xp)
                put("streakDays", p.streakDays)
                put("lastReadDate", p.lastReadDate)
                put("lastWpm", p.lastWpm)
                put("minutesToday", p.minutesToday)
                put("dob", p.dob)
                put("userClass", p.userClass)
                put("mobile", p.mobile)
                put("isSetupDone", p.isSetupDone)
                put("isNodeActive", p.isNodeActive)
                put("nodePoints", p.nodePoints)
                put("nodeMinutesToday", p.nodeMinutesToday)
                put("nodeLastStartTime", p.nodeLastStartTime)
                put("isVisibleLocally", p.isVisibleLocally)
            })
        }
        prefs.edit().putString("profiles_json", arr.toString()).apply()
    }

    fun hasCompletedInitialSetup(): Boolean {
        val list = getProfiles()
        if (list.isEmpty()) return false
        return getActiveProfile().isSetupDone
    }

    fun getActiveProfileId(): String {
        val saved = prefs.getString("active_profile_id", "") ?: ""
        val profiles = getProfiles()
        if (saved.isNotEmpty() && profiles.any { it.id == saved }) return saved
        return profiles.firstOrNull()?.id ?: ""
    }

    fun setActiveProfileId(id: String) {
        prefs.edit().putString("active_profile_id", id).apply()
    }

    fun getActiveProfile(): UserProfile {
        val profiles = getProfiles()
        val activeId = getActiveProfileId()
        return profiles.firstOrNull { it.id == activeId }
            ?: profiles.firstOrNull()
            ?: UserProfile(id = "default_rodiyabuddy", name = "New Reader", isSetupDone = false)
    }

    fun createProfile(
        name: String,
        dob: String = "",
        userClass: String = "",
        mobile: String = "",
        makeActive: Boolean = true
    ): UserProfile {
        val list = getProfiles().toMutableList()
        val id = "p_" + UUID.randomUUID().toString().take(8)
        val p = UserProfile(
            id = id,
            name = name.trim().ifBlank { "Reader" },
            dob = dob.trim(),
            userClass = userClass.trim(),
            mobile = mobile.trim(),
            isSetupDone = true
        )
        list.add(p)
        saveProfiles(list)
        if (makeActive) setActiveProfileId(id)
        getProfileBooksDir(id)
        return p
    }

    fun updateActiveProfile(updated: UserProfile) {
        val list = getProfiles().toMutableList()
        val idx = list.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            list[idx] = updated
        } else {
            list.add(updated)
        }
        saveProfiles(list)
    }

    fun deleteProfile(id: String) {
        val list = getProfiles().filterNot { it.id == id }
        saveProfiles(list)
        val dir = File(profilesRoot, id)
        if (dir.exists()) dir.deleteRecursively()
        if (getActiveProfileId() == id && list.isNotEmpty()) {
            setActiveProfileId(list.first().id)
        }
    }

    // ================= BOOKS PER PROFILE =================
    fun getProfileBooksDir(profileId: String): File {
        val dir = File(profilesRoot, "$profileId/books")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun getBooksMetaFile(profileId: String): File {
        val dir = File(profilesRoot, profileId)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "books_meta.json")
    }

    fun getBooksForProfile(profileId: String): List<BookMeta> {
        val f = getBooksMetaFile(profileId)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val list = mutableListOf<BookMeta>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    BookMeta(
                        fileName = o.getString("fileName"),
                        title = o.optString("title", o.getString("fileName")),
                        pillar = o.optString("pillar", "Other / General"),
                        contentHash = o.optString("contentHash", ""),
                        status = o.optString("status", "approved"),
                        ratingSum = o.optInt("ratingSum", 0),
                        ratingCount = o.optInt("ratingCount", 0),
                        bookLevel = o.optInt("bookLevel", 1)
                    )
                )
            }
            list.sortedByDescending { it.averageRating }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveBooksForProfile(profileId: String, books: List<BookMeta>) {
        val arr = JSONArray()
        books.forEach { b ->
            arr.put(JSONObject().apply {
                put("fileName", b.fileName)
                put("title", b.title)
                put("pillar", b.pillar)
                put("contentHash", b.contentHash)
                put("status", b.status)
                put("ratingSum", b.ratingSum)
                put("ratingCount", b.ratingCount)
                put("bookLevel", b.safeLevel)
            })
        }
        getBooksMetaFile(profileId).writeText(arr.toString())
    }

    fun addBookToProfile(
        profileId: String,
        fileName: String,
        content: String,
        pillar: String,
        contentHash: String,
        status: String = "approved",
        bookLevel: Int = 1
    ) {
        val dir = getProfileBooksDir(profileId)
        val outFile = File(dir, "$fileName.txt")
        outFile.writeText(content)

        val current = getBooksForProfile(profileId).toMutableList()
        current.removeAll { it.fileName == fileName }
        val cleanTitle = fileName.substringBeforeLast(".").replace("_", " ")
        current.add(
            BookMeta(
                fileName = fileName,
                title = cleanTitle,
                pillar = pillar,
                contentHash = contentHash,
                status = status,
                bookLevel = bookLevel.coerceIn(1, 12)
            )
        )
        saveBooksForProfile(profileId, current)
    }

    fun readBookContent(profileId: String, fileName: String): String {
        val f = File(getProfileBooksDir(profileId), "$fileName.txt")
        return if (f.exists()) f.readText() else ""
    }

    fun deleteBookFromProfile(profileId: String, fileName: String) {
        val f = File(getProfileBooksDir(profileId), "$fileName.txt")
        if (f.exists()) f.delete()
        val rawPdf = File(getProfileBooksDir(profileId), fileName)
        if (rawPdf.exists()) rawPdf.delete()
        val current = getBooksForProfile(profileId).filterNot { it.fileName == fileName }
        saveBooksForProfile(profileId, current)
    }

    fun rateBook(profile: UserProfile, fileName: String, stars: Int) {
        val current = getBooksForProfile(profile.id).toMutableList()
        val b = current.firstOrNull { it.fileName == fileName } ?: return
        val weight = if (profile.isVerifiedContributor) 2 else 1
        b.ratingSum += (stars * weight)
        b.ratingCount += weight
        saveBooksForProfile(profile.id, current)
    }

    // ================= .RODIYA MASTER BACKUP =================
    fun exportAllProfilesToRodiya(): File {
        val root = JSONObject()
        val arr = JSONArray()
        getProfiles().forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("xp", p.xp)
                put("streakDays", p.streakDays)
                put("lastReadDate", p.lastReadDate)
                put("lastWpm", p.lastWpm)
                put("minutesToday", p.minutesToday)
                put("dob", p.dob)
                put("userClass", p.userClass)
                put("mobile", p.mobile)
                put("isSetupDone", p.isSetupDone)
                put("isNodeActive", p.isNodeActive)
                put("nodePoints", p.nodePoints)
                put("nodeMinutesToday", p.nodeMinutesToday)
                put("nodeLastStartTime", p.nodeLastStartTime)
                put("isVisibleLocally", p.isVisibleLocally)
            })
        }
        root.put("profiles", arr)
        root.put("activeId", getActiveProfileId())

        val dlDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "RodiyaBuddy"
        )
        if (!dlDir.exists()) dlDir.mkdirs()
        val file = File(dlDir, "RodiyaBackup_${System.currentTimeMillis()}.rodiya")
        file.writeText(root.toString(2))
        return file
    }

    fun restoreAllProfilesFromRodiya(rawJson: String): Boolean {
        return try {
            val root = JSONObject(rawJson)
            val arr = root.getJSONArray("profiles")
            prefs.edit().putString("profiles_json", arr.toString()).apply()
            val activeId = root.optString("activeId", "")
            if (activeId.isNotEmpty()) setActiveProfileId(activeId)
            true
        } catch (e: Exception) {
            false
        }
    }
}
