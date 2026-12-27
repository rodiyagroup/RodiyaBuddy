package com.rodiyabuddy.app

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UserProfile(
    val id: String,
    val name: String,
    var xp: Int = 0,
    var streakDays: Int = 0,
    var minutesToday: Int = 0,
    var lastWpm: Int = 0,
    var lastDate: String = "",
    var lastReadDate: String = "",
    val recoveryPhrase: String = ""
) {
    val level: Int get() = (xp / 500) + 1
    val xpInLevel: Int get() = xp % 500
    val isVerifiedContributor: Boolean get() = xp >= 500
}

data class LocalBook(
    val fileName: String,
    val title: String,
    val pillar: String,
    val totalRatingSum: Double = 0.0,
    val ratingCount: Int = 0,
    val weightedScore: Double = 0.0,
    val contentHash: String = "",
    val status: String = "approved", // approved, pending, blocked
    val submittedAt: Long = 0L
) {
    val averageRating: Double
        get() = if (ratingCount == 0) 0.0 else totalRatingSum / ratingCount

    // 72-hour auto-approve rule (if not in blockedHashes)
    fun isVisibleOnline(nowMillis: Long, blockedHashes: Set<String>): Boolean {
        if (contentHash.isNotEmpty() && blockedHashes.contains(contentHash)) return false
        if (status == "blocked") return false
        if (status == "approved") return true
        val threeDaysMillis = 72L * 60L * 60L * 1000L
        return status == "pending" && submittedAt > 0L && (nowMillis - submittedAt) >= threeDaysMillis
    }
}

class StorageManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("RodiyaBuddyV2", Context.MODE_PRIVATE)

    private fun todayStr(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    private fun generateRecoveryPhrase(): String {
        val words = listOf(
            "book", "page", "read", "note", "lamp", "desk", "star", "mind",
            "path", "calm", "leaf", "ink", "word", "time", "seed", "grow",
            "warm", "mint", "dark", "dawn", "hill", "road", "rain", "wind"
        )
        return (1..12).joinToString(" ") { words.random() }
    }

    // --- Theme & Reader Settings ---
    fun getThemeIndex(): Int = prefs.getInt("theme_index", 0)
    fun setThemeIndex(idx: Int) = prefs.edit().putInt("theme_index", idx).apply()

    fun getFontSize(): Float = prefs.getFloat("font_size", 16f)
    fun setFontSize(size: Float) = prefs.edit().putFloat("font_size", size).apply()

    // --- Moderation Lists (Hashes & Banned Users) ---
    fun getBlockedHashes(): Set<String> =
        prefs.getStringSet("blocked_hashes", emptySet()) ?: emptySet()

    fun blockHash(hash: String) {
        val updated = getBlockedHashes().toMutableSet()
        updated.add(hash)
        prefs.edit().putStringSet("blocked_hashes", updated).apply()
    }

    fun getBannedKeys(): Set<String> =
        prefs.getStringSet("banned_keys", emptySet()) ?: emptySet()

    fun banUserKey(key: String) {
        val updated = getBannedKeys().toMutableSet()
        updated.add(key)
        prefs.edit().putStringSet("banned_keys", updated).apply()
    }

    // --- Multi-Profile Management ---
    fun getProfiles(): MutableList<UserProfile> {
        val raw = prefs.getString("profiles_json", null)
        val list = mutableListOf<UserProfile>()
        if (raw == null) {
            val defaultProfile = UserProfile(
                id = "default_rodiyabuddy",
                name = "RodiyaBuddy",
                lastDate = todayStr(),
                recoveryPhrase = generateRecoveryPhrase()
            )
            list.add(defaultProfile)
            saveProfiles(list)
            setActiveProfileId(defaultProfile.id)
            return list
        }
        val arr = JSONArray(raw)
        val today = todayStr()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val savedDate = o.optString("lastDate", "")
            list.add(
                UserProfile(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    xp = o.optInt("xp", 0),
                    streakDays = o.optInt("streakDays", 0),
                    minutesToday = if (savedDate == today) o.optInt("minutesToday", 0) else 0,
                    lastWpm = o.optInt("lastWpm", 0),
                    lastDate = today,
                    lastReadDate = o.optString("lastReadDate", ""),
                    recoveryPhrase = o.optString("recoveryPhrase", generateRecoveryPhrase())
                )
            )
        }
        return list
    }

    fun saveProfiles(profiles: List<UserProfile>) {
        val arr = JSONArray()
        profiles.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("xp", p.xp)
                put("streakDays", p.streakDays)
                put("minutesToday", p.minutesToday)
                put("lastWpm", p.lastWpm)
                put("lastDate", p.lastDate)
                put("lastReadDate", p.lastReadDate)
                put("recoveryPhrase", p.recoveryPhrase)
            })
        }
        prefs.edit().putString("profiles_json", arr.toString()).apply()
    }

    fun getActiveProfileId(): String =
        prefs.getString("active_profile_id", "default_rodiyabuddy") ?: "default_rodiyabuddy"

    fun setActiveProfileId(id: String) =
        prefs.edit().putString("active_profile_id", id).apply()

    fun getActiveProfile(): UserProfile {
        val all = getProfiles()
        return all.find { it.id == getActiveProfileId() } ?: all.first()
    }

    fun createProfile(name: String): UserProfile {
        val cleanName = name.trim().ifEmpty { "RodiyaBuddy" }
        val newId = "p_${System.currentTimeMillis()}"
        val profile = UserProfile(
            id = newId,
            name = cleanName,
            lastDate = todayStr(),
            recoveryPhrase = generateRecoveryPhrase()
        )
        val all = getProfiles()
        all.add(profile)
        saveProfiles(all)
        setActiveProfileId(newId)
        getProfileBooksDir(newId).mkdirs()
        return profile
    }

    fun deleteProfile(profileId: String): Boolean {
        val all = getProfiles()
        if (all.size <= 1) return false // Kam se kam 1 profile bachi rehni chahiye
        val removed = all.removeAll { it.id == profileId }
        if (removed) {
            saveProfiles(all)
            prefs.edit().remove(getBooksMetaKey(profileId)).apply()
            File(context.filesDir, "profiles/$profileId").deleteRecursively()
            if (getActiveProfileId() == profileId) {
                setActiveProfileId(all.first().id)
            }
        }
        return removed
    }

    fun updateActiveProfile(updated: UserProfile) {
        val all = getProfiles()
        val idx = all.indexOfFirst { it.id == updated.id }
        if (idx != -1) {
            all[idx] = updated
            saveProfiles(all)
        }
    }

    // --- Profile-Specific Books Folder ---
    fun getProfileBooksDir(profileId: String): File {
        val dir = File(context.filesDir, "profiles/$profileId/books")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun getBooksMetaKey(profileId: String) = "books_meta_$profileId"

    fun getBooksForProfile(profileId: String): MutableList<LocalBook> {
        val raw = prefs.getString(getBooksMetaKey(profileId), "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<LocalBook>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                LocalBook(
                    fileName = o.getString("fileName"),
                    title = o.getString("title"),
                    pillar = o.optString("pillar", "General"),
                    totalRatingSum = o.optDouble("totalRatingSum", 0.0),
                    ratingCount = o.optInt("ratingCount", 0),
                    weightedScore = o.optDouble("weightedScore", 0.0),
                    contentHash = o.optString("contentHash", ""),
                    status = o.optString("status", "approved"),
                    submittedAt = o.optLong("submittedAt", 0L)
                )
            )
        }
        list.sortByDescending { it.weightedScore }
        return list
    }

    fun saveBooksForProfile(profileId: String, books: List<LocalBook>) {
        val arr = JSONArray()
        books.forEach { b ->
            arr.put(JSONObject().apply {
                put("fileName", b.fileName)
                put("title", b.title)
                put("pillar", b.pillar)
                put("totalRatingSum", b.totalRatingSum)
                put("ratingCount", b.ratingCount)
                put("weightedScore", b.weightedScore)
                put("contentHash", b.contentHash)
                put("status", b.status)
                put("submittedAt", b.submittedAt)
            })
        }
        prefs.edit().putString(getBooksMetaKey(profileId), arr.toString()).apply()
    }

    fun addBookToProfile(
        profileId: String,
        fileName: String,
        content: String,
        pillar: String = "General",
        contentHash: String = "",
        status: String = "approved"
    ) {
        val safeName = fileName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
        val file = File(getProfileBooksDir(profileId), safeName)
        file.writeText(content)

        val books = getBooksForProfile(profileId)
        val title = safeName.removeSuffix(".txt").removeSuffix(".md").replace("_", " ")
        if (books.none { it.fileName == safeName }) {
            books.add(
                LocalBook(
                    fileName = safeName,
                    title = title,
                    pillar = pillar,
                    contentHash = contentHash,
                    status = status,
                    submittedAt = System.currentTimeMillis()
                )
            )
            saveBooksForProfile(profileId, books)
        }
    }

    fun deleteBookFromProfile(profileId: String, fileName: String) {
        val books = getBooksForProfile(profileId)
        books.removeAll { it.fileName == fileName }
        saveBooksForProfile(profileId, books)
        val file = File(getProfileBooksDir(profileId), fileName)
        if (file.exists()) file.delete()
    }

    fun readBookContent(profileId: String, fileName: String): String {
        val file = File(getProfileBooksDir(profileId), fileName)
        return if (file.exists()) file.readText() else ""
    }

    // --- XP-Weighted Rating System ---
    fun rateBook(profile: UserProfile, fileName: String, stars: Int) {
        val books = getBooksForProfile(profile.id)
        val idx = books.indexOfFirst { it.fileName == fileName }
        if (idx != -1) {
            val old = books[idx]
            val weight = 1.0 + (profile.level * 0.25)
            val newSum = old.totalRatingSum + stars
            val newCount = old.ratingCount + 1
            val newWeighted = ((old.weightedScore * old.ratingCount) + (stars * weight)) / newCount
            books[idx] = old.copy(
                totalRatingSum = newSum,
                ratingCount = newCount,
                weightedScore = newWeighted
            )
            saveBooksForProfile(profile.id, books)
        }
    }

    // --- Master .rodiya Backup & Restore (All Profiles) ---
    fun exportAllProfilesToRodiya(): File {
        val root = JSONObject()
        root.put("version", 1)
        root.put("app", "RodiyaBuddy")
        root.put("activeProfileId", getActiveProfileId())
        root.put("themeIndex", getThemeIndex())
        root.put("fontSize", getFontSize().toDouble())

        val profilesArr = JSONArray()
        getProfiles().forEach { p ->
            val pObj = JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("xp", p.xp)
                put("streakDays", p.streakDays)
                put("minutesToday", p.minutesToday)
                put("lastWpm", p.lastWpm)
                put("lastDate", p.lastDate)
                put("lastReadDate", p.lastReadDate)
                put("recoveryPhrase", p.recoveryPhrase)
            }
            val booksMeta = JSONArray()
            getBooksForProfile(p.id).forEach { b ->
                booksMeta.put(JSONObject().apply {
                    put("fileName", b.fileName)
                    put("title", b.title)
                    put("pillar", b.pillar)
                    put("totalRatingSum", b.totalRatingSum)
                    put("ratingCount", b.ratingCount)
                    put("weightedScore", b.weightedScore)
                    put("contentHash", b.contentHash)
                    put("status", b.status)
                    put("submittedAt", b.submittedAt)
                })
            }
            pObj.put("books", booksMeta)
            profilesArr.put(pObj)
        }
        root.put("profiles", profilesArr)

        val downloadsDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "RodiyaBuddy"
        )
        if (!downloadsDir.exists()) downloadsDir.mkdirs()
        val backupFile = File(downloadsDir, "RodiyaBuddy_Backup.rodiya")
        backupFile.writeText(root.toString(2))
        return backupFile
    }

    fun restoreAllProfilesFromRodiya(jsonText: String): Boolean {
        return try {
            val root = JSONObject(jsonText)
            if (root.optString("app") != "RodiyaBuddy") return false
            val arr = root.getJSONArray("profiles")
            val restoredProfiles = mutableListOf<UserProfile>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = UserProfile(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    xp = o.optInt("xp", 0),
                    streakDays = o.optInt("streakDays", 0),
                    minutesToday = o.optInt("minutesToday", 0),
                    lastWpm = o.optInt("lastWpm", 0),
                    lastDate = o.optString("lastDate", todayStr()),
                    lastReadDate = o.optString("lastReadDate", ""),
                    recoveryPhrase = o.optString("recoveryPhrase", generateRecoveryPhrase())
                )
                restoredProfiles.add(p)

                val booksArr = o.optJSONArray("books")
                if (booksArr != null) {
                    val books = mutableListOf<LocalBook>()
                    for (j in 0 until booksArr.length()) {
                        val b = booksArr.getJSONObject(j)
                        books.add(
                            LocalBook(
                                fileName = b.getString("fileName"),
                                title = b.getString("title"),
                                pillar = b.optString("pillar", "General"),
                                totalRatingSum = b.optDouble("totalRatingSum", 0.0),
                                ratingCount = b.optInt("ratingCount", 0),
                                weightedScore = b.optDouble("weightedScore", 0.0),
                                contentHash = b.optString("contentHash", ""),
                                status = b.optString("status", "approved"),
                                submittedAt = b.optLong("submittedAt", 0L)
                            )
                        )
                    }
                    saveBooksForProfile(p.id, books)
                }
            }
            if (restoredProfiles.isNotEmpty()) {
                saveProfiles(restoredProfiles)
                setActiveProfileId(root.optString("activeProfileId", restoredProfiles.first().id))
                setThemeIndex(root.optInt("themeIndex", 0))
                setFontSize(root.optDouble("fontSize", 16.0).toFloat())
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }
}
