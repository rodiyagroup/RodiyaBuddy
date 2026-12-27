package com.rodiyabuddy.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Eye-friendly Sepia Background
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F4ECD8"))
        }

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 48, 40, 48)
        }

        // --- 1. Top Profile Header (Name, Level, WPM, Books, Today) ---
        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 32)
            background = createRoundedBg("#FFFDF7", 28f, "#E0D6C3")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 36 }
        }

        val profileTitle = TextView(this).apply {
            text = "RodiyaBuddy • Guest Profile"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#2E261C"))
        }

        val levelText = TextView(this).apply {
            text = "Level 1 — Starter Reader (0 XP)"
            textSize = 14f
            setTextColor(Color.parseColor("#6B5B47"))
            setPadding(0, 6, 0, 20)
        }

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 3f
        }

        statsRow.addView(createStatPill("Speed", "0 WPM"))
        statsRow.addView(createStatPill("Books", "0"))
        statsRow.addView(createStatPill("Today", "0m"))

        headerCard.addView(profileTitle)
        headerCard.addView(levelText)
        headerCard.addView(statsRow)
        mainLayout.addView(headerCard)

        // --- 2. Section Heading ---
        val sectionTitle = TextView(this).apply {
            text = "8 Core Pillars"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#3B3226"))
            setPadding(8, 0, 0, 20)
        }
        mainLayout.addView(sectionTitle)

        // --- 3. Load 8 Pillars from syllabus.json ---
        try {
            val jsonString = assets.open("syllabus.json").bufferedReader().use { it.readText() }
            val jsonObj = JSONObject(jsonString)
            val pillars = jsonObj.getJSONArray("pillars")

            for (i in 0 until pillars.length()) {
                val pillar = pillars.getJSONObject(i)
                val name = pillar.getString("name")

                val pillarCard = TextView(this).apply {
                    text = "${i + 1}.  $name"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#3B3226"))
                    setPadding(36, 36, 36, 36)
                    background = createRoundedBg("#FFFDF7", 24f, "#E0D6C3")
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 20 }
                    setOnClickListener {
                        Toast.makeText(
                            this@MainActivity,
                            "$name — Books coming in next step!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                mainLayout.addView(pillarCard)
            }
        } catch (e: Exception) {
            val errorText = TextView(this).apply {
                text = "syllabus.json load error: ${e.message}"
                setTextColor(Color.RED)
            }
            mainLayout.addView(errorText)
        }

        scrollView.addView(mainLayout)
        setContentView(scrollView)
    }

    private fun createStatPill(label: String, value: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16, 18, 16, 18)
            background = createRoundedBg("#F4ECD8", 18f, "#D8CCB8")
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 6, 0)
            }

            addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#2E261C"))
                gravity = Gravity.CENTER
            })

            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 12f
                setTextColor(Color.parseColor("#6B5B47"))
                gravity = Gravity.CENTER
            })
        }
    }

    private fun createRoundedBg(bgColor: String, radius: Float, strokeColor: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgColor))
            cornerRadius = radius
            setStroke(2, Color.parseColor(strokeColor))
        }
    }
}
