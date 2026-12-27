package com.rodiyabuddy.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.Locale

class OfflineDictionary(private val context: Context) {

    private val customFile = File(context.filesDir, "custom_dictionary.json")
    private val wordMap = mutableMapOf<String, String>()

    init {
        loadDefaultWords()
        loadCustomWords()
    }

    private fun loadDefaultWords() {
        // Starter offline dictionary (English -> Simple Meaning + Hindi)
        val defaults = mapOf(
            "focus" to "Concentrate attention on one thing (ध्यान केंद्रित करना)",
            "habit" to "A regular practice done often (आदत)",
            "knowledge" to "Facts, information, and skills gained through learning (ज्ञान)",
            "wisdom" to "Ability to use knowledge with good judgment (बुद्धिमत्ता / विवेक)",
            "discipline" to "Training yourself to follow rules consistently (अनुशासन)",
            "resilience" to "Ability to recover quickly from difficulties (लचीलापन / डटे रहना)",
            "perspective" to "A particular way of thinking about something (दृष्टिकोण)",
            "clarity" to "Quality of being clear and easy to understand (स्पष्टता)",
            "strategy" to "A plan of action to achieve a long-term goal (रणनीति)",
            "consistency" to "Doing something the same way steadily over time (निरंतरता)",
            "curiosity" to "Strong desire to know or learn something (जिज्ञासा)",
            "algorithm" to "Step-by-step set of instructions to solve a problem (कलन विधि / नियम)",
            "decentralized" to "Controlled by many peers instead of one central authority (विकेंद्रीकृत)",
            "protocol" to "Official set of rules for sharing data between devices (प्रोटोकॉल / नियम)",
            "encryption" to "Locking data into secret code for privacy (एन्क्रिप्शन / कूटलेखन)",
            "syllabus" to "Summary of topics to be studied in a course (पाठ्यक्रम)",
            "constitution" to "Fundamental laws by which a country is governed (संविधान)",
            "economy" to "System of production, trade, and use of money (अर्थव्यवस्था)"
        )
        wordMap.putAll(defaults)
    }

    private fun loadCustomWords() {
        if (!customFile.exists()) return
        try {
            val json = JSONObject(customFile.readText())
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next().lowercase(Locale.ROOT).trim()
                wordMap[key] = json.getString(key)
            }
        } catch (_: Exception) {
            // Ignore malformed custom file
        }
    }

    fun lookup(rawWord: String): String {
        val clean = rawWord
            .lowercase(Locale.ROOT)
            .replace("[^a-z]".toRegex(), "")
            .trim()
        if (clean.isEmpty()) return "Kripya koi sahi shabd likhein."
        return wordMap[clean] ?: "'$clean' abhi offline dictionary mein nahi mila."
    }

    fun addWord(word: String, meaning: String) {
        val clean = word.lowercase(Locale.ROOT).trim()
        if (clean.isEmpty() || meaning.isBlank()) return
        wordMap[clean] = meaning.trim()
        saveCustomWords()
    }

    fun importDictionaryJson(jsonText: String): Int {
        return try {
            val json = JSONObject(jsonText)
            var count = 0
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next().lowercase(Locale.ROOT).trim()
                if (k.isNotEmpty()) {
                    wordMap[k] = json.getString(k)
                    count++
                }
            }
            saveCustomWords()
            count
        } catch (_: Exception) {
            0
        }
    }

    private fun saveCustomWords() {
        val obj = JSONObject()
        wordMap.forEach { (k, v) -> obj.put(k, v) }
        customFile.writeText(obj.toString())
    }

    fun totalWords(): Int = wordMap.size
}
