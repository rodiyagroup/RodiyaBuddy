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

    fun totalWords(): Int = builtIn.size + getUserWords().length()
}
