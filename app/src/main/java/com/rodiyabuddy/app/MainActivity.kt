package com.rodiyabuddy.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var isDarkMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderUI()
    }

    private fun renderUI() {
        val bgHex = if (isDarkMode) "#121212" else "#F4ECD8"
        val cardHex = if (isDarkMode) "#1E1E1E" else "#FFFDF7"
        val strokeHex = if (isDarkMode) "#2E2E2E" else "#E2D7C3"
        val textMainHex = if (isDarkMode) "#ECECEC" else "#2B2219"
        val textSubHex = if (isDarkMode) "#9E9E9E" else "#6E5D4A"
        val accentHex = if (isDarkMode) "#D4A373" else "#8B5E34"
        val pillBgHex = if (isDarkMode) "#282828" else "#F3EBDA"

        // Status bar aur Navigation bar ko theme ke saath match karna
        window.statusBarColor = Color.parseColor(bgHex)
        window.navigationBarColor = Color.parseColor(bgHex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = if (isDarkMode) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor(bgHex))
            isVerticalScrollBarEnabled = false
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 36, 40, 60)
        }

        // --- 1. Top App Bar (Brand + Theme Toggle) ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 28 }
        }

        val brandText = TextView(this).apply {
            text = "RodiyaBuddy"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val themeBtn = TextView(this).apply {
            text = if (isDarkMode) "☀️ Sepia" else "🌙 Dark"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(28, 14, 28, 14)
            background = roundedBg(cardHex, 40f, strokeHex)
            setOnClickListener {
                isDarkMode = !isDarkMode
                renderUI()
            }
        }

        topBar.addView(brandText)
        topBar.addView(themeBtn)
        root.addView(topBar)

        // --- 2. Upgraded Profile Header Card ---
        val profileCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 36, 36, 36)
            background = roundedBg(cardHex, 36f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 28 }
        }

        val profileTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Circular Avatar
        val avatar = TextView(this).apply {
            text = "R"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(accentHex, 100f, accentHex)
            layoutParams = LinearLayout.LayoutParams(110, 110).apply { rightMargin = 28 }
        }

        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        nameCol.addView(TextView(this).apply {
            text = "Guest Reader"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        nameCol.addView(TextView(this).apply {
            text = "Level 1 • Starter Reader"
            textSize = 13f
            setTextColor(Color.parseColor(textSubHex))
        })

        val streakBadge = TextView(this).apply {
            text = "🔥 0d"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(22, 12, 22, 12)
            background = roundedBg(pillBgHex, 30f, strokeHex)
        }

        profileTop.addView(avatar)
        profileTop.addView(nameCol)
        profileTop.addView(streakBadge)
        profileCard.addView(profileTop)

        // XP Progress Bar
        val xpLabelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 28, 0, 8)
        }
        xpLabelRow.addView(TextView(this).apply {
            text = "XP Progress"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        xpLabelRow.addView(TextView(this).apply {
            text = "0 / 500 XP"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        profileCard.addView(xpLabelRow)

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 500
            progress = 15 // minimal visual fill
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(accentHex))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(pillBgHex))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                16
            ).apply { bottomMargin = 28 }
        }
        profileCard.addView(progressBar)

        // Stats Row
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 3f
        }
        statsRow.addView(createStatPill("Speed", "0 WPM", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Books", "0", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Today", "0m", pillBgHex, strokeHex, textMainHex, textSubHex))
        profileCard.addView(statsRow)
        root.addView(profileCard)

        // --- 3. Continue Reading Banner ---
        val continueCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(36, 28, 36, 28)
            background = roundedBg(accentHex, 28f, accentHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 36 }
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Book Reader jaldi judne wala hai!", Toast.LENGTH_SHORT).show()
            }
        }
        val continueTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        continueTextCol.addView(TextView(this).apply {
            text = "Continue Reading"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        continueTextCol.addView(TextView(this).apply {
            text = "Abhi koi book active nahi hai • Tap karein"
            textSize = 12f
            setTextColor(Color.parseColor("#F5E6D3"))
        })
        continueCard.addView(continueTextCol)
        continueCard.addView(TextView(this).apply {
            text = "→"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        root.addView(continueCard)

        // --- 4. 8 Core Pillars (2-Column Grid) ---
        root.addView(TextView(this).apply {
            text = "Explore 8 Pillars"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(4, 0, 0, 20)
        })

        val icons = listOf("📚", "📐", "🔬", "🌍", "💻", "🎨", "💪", "🧠")

        try {
            val jsonString = assets.open("syllabus.json").bufferedReader().use { it.readText() }
            val pillars = JSONObject(jsonString).getJSONArray("pillars")

            var i = 0
            while (i < pillars.length()) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    weightSum = 2f
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 20 }
                }

                for (j in 0..1) {
                    if (i + j < pillars.length()) {
                        val pillar = pillars.getJSONObject(i + j)
                        val name = pillar.getString("name")
                        val icon = icons.getOrElse(i + j) { "📖" }

                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(30, 32, 30, 32)
                            background = roundedBg(cardHex, 28f, strokeHex)
                            layoutParams = LinearLayout.LayoutParams(
                                0,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                1f
                            ).apply {
                                if (j == 0) rightMargin = 10 else leftMargin = 10
                            }
                            setOnClickListener {
                                Toast.makeText(this@MainActivity, "$name — Books coming soon!", Toast.LENGTH_SHORT).show()
                            }
                        }

                        card.addView(TextView(this).apply {
                            text = icon
                            textSize = 26f
                            setPadding(0, 0, 0, 14)
                        })

                        card.addView(TextView(this).apply {
                            text = name
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor(textMainHex))
                            maxLines = 2
                            minLines = 2
                        })

                        card.addView(TextView(this).apply {
                            text = "0 Books"
                            textSize = 12f
                            setTextColor(Color.parseColor(textSubHex))
                            setPadding(0, 10, 0, 0)
                        })

                        row.addView(card)
                    }
                }
                root.addView(row)
                i += 2
            }
        } catch (e: Exception) {
            root.addView(TextView(this).apply {
                text = "syllabus.json error: ${e.message}"
                setTextColor(Color.RED)
            })
        }

        scrollView.addView(root)
        setContentView(scrollView)
    }

    private fun createStatPill(
        label: String,
        value: String,
        bgHex: String,
        strokeHex: String,
        textMainHex: String,
        textSubHex: String
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(14, 18, 14, 18)
            background = roundedBg(bgHex, 20f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 6, 0)
            }
            addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                gravity = Gravity.CENTER
            })
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 11f
                setTextColor(Color.parseColor(textSubHex))
                gravity = Gravity.CENTER
            })
        }
    }

    private fun roundedBg(bgColor: String, radius: Float, strokeColor: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(bgColor))
            cornerRadius = radius
            setStroke(2, Color.parseColor(strokeColor))
        }
    }
}
