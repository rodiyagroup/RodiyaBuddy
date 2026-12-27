package com.rodiyabuddy.app

import android.content.Context
import org.json.JSONObject

class OfflineDictionary(context: Context) {

    private val prefs = context.getSharedPreferences("RodiyaDictPrefs", Context.MODE_PRIVATE)

    private val builtIn = mapOf(
        "focus" to "Dhyan / Ekagrata (complete attention)",
        "wisdom" to "Buddhi / Gyan (deep understanding)",
        "habit" to "Aadat (regular practice)",
        "discipline" to "Anushasan (self-control)",
        "knowledge" to "Gyan (facts and skills)",
        "energy" to "Urja (strength and vitality)",
        "curiosity" to "Jigyasa (desire to learn)",
        "patience" to "Dhairya (ability to wait calmly)",
        "courage" to "Sahas (bravery)",
        "clarity" to "Spashtata (clearness of thought)"
    )

    private fun getUserWords(): JSONObject {
        return try {
            JSONObject(prefs.getString("user_words", "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
    }

    fun lookup(rawWord: String): String {
        val word = rawWord.trim().lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")
        if (word.isEmpty()) return ""
        val user = getUserWords()
        if (user.has(word)) return user.getString(word)
        return builtIn[word] ?: ""
    }

    fun addOrUpdateWord(rawWord: String, meaning: String) {
        val word = rawWord.trim().lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")
        if (word.isEmpty() || meaning.isBlank()) return
        val user = getUserWords()
        user.put(word, meaning.trim())
        prefs.edit().putString("user_words", user.toString()).apply()
    }

    fun importFromText(rawContent: String): Int {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return 0
        val user = getUserWords()
        var added = 0

        if (trimmed.startsWith("{")) {
            try {
                val obj = JSONObject(trimmed)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next().trim().lowercase()
                    val v = obj.optString(k, "").trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        user.put(k, v)
                        added++
                    }
                }
            } catch (_: Exception) {}
        } else {
            trimmed.lineSequence().forEach { line ->
                val clean = line.trim()
                val sep = when {
                    clean.contains("=") -> "="
                    clean.contains(":") -> ":"
                    clean.contains("\t") -> "\t"
                    else -> ""
                }
                if (sep.isNotEmpty()) {
                    val parts = clean.split(sep, limit = 2)
                    val k = parts[0].trim().lowercase()
                    val v = parts[1].trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        user.put(k, v)
                        added++
                    }
                }
            }
        }
        prefs.edit().putString("user_words", user.toString()).apply()
        return added
    }

    fun totalWords(): Int = builtIn.size + getUserWords().length()
}
