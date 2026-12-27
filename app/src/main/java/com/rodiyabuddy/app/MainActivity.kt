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
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var isDarkMode = false
    private var readerFontSize = 16f
    private var currentScreen = "HOME" // HOME, PILLAR, READER
    private var selectedPillarName = ""
    private var selectedBookTitle = ""
    private var selectedBookContent = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderUI()
    }

    private fun getColors(): Map<String, String> {
        return if (isDarkMode) {
            mapOf(
                "bg" to "#121212",
                "card" to "#1E1E1E",
                "stroke" to "#2E2E2E",
                "textMain" to "#ECECEC",
                "textSub" to "#9E9E9E",
                "accent" to "#D4A373",
                "pillBg" to "#282828"
            )
        } else {
            mapOf(
                "bg" to "#F4ECD8",
                "card" to "#FFFDF7",
                "stroke" to "#E2D7C3",
                "textMain" to "#2B2219",
                "textSub" to "#6E5D4A",
                "accent" to "#8B5E34",
                "pillBg" to "#F3EBDA"
            )
        }
    }

    private fun renderUI() {
        val c = getColors()
        val bgHex = c["bg"]!!
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!
        val pillBgHex = c["pillBg"]!!

        window.statusBarColor = Color.parseColor(bgHex)
        window.navigationBarColor = Color.parseColor(bgHex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = if (isDarkMode) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        // Main outer layout (Sticky Top Bar + Scrollable Content)
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(bgHex))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // --- STICKY TOP BAR ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(40, 32, 40, 20)
            setBackgroundColor(Color.parseColor(bgHex))
        }

        if (currentScreen != "HOME") {
            val backBtn = TextView(this).apply {
                text = "←"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                setPadding(0, 0, 28, 0)
                setOnClickListener {
                    currentScreen = if (currentScreen == "READER") "PILLAR" else "HOME"
                    renderUI()
                }
            }
            topBar.addView(backBtn)
        }

        val titleText = TextView(this).apply {
            text = when (currentScreen) {
                "PILLAR" -> selectedPillarName
                "READER" -> selectedBookTitle
                else -> "RodiyaBuddy"
            }
            textSize = if (currentScreen == "HOME") 22f else 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(titleText)

        val themeBtn = TextView(this).apply {
            text = if (isDarkMode) "☀️ Sepia" else "🌙 Dark"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(26, 12, 26, 12)
            background = roundedBg(cardHex, 40f, strokeHex)
            setOnClickListener {
                isDarkMode = !isDarkMode
                renderUI()
            }
        }
        topBar.addView(themeBtn)
        outer.addView(topBar)

        // Divider line under Sticky Top Bar
        outer.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(strokeHex))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2)
        })

        // --- SCROLLABLE BODY ---
        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 28, 40, 60)
        }

        when (currentScreen) {
            "HOME" -> buildHomeScreen(body, c)
            "PILLAR" -> buildPillarScreen(body, c)
            "READER" -> buildReaderScreen(body, c)
        }

        scrollView.addView(body)
        outer.addView(scrollView)
        setContentView(outer)
    }

    private fun buildHomeScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!
        val pillBgHex = c["pillBg"]!!

        // Profile Card
        val profileCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 32)
            background = roundedBg(cardHex, 32f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 28 }
        }

        val profileTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        profileTop.addView(TextView(this).apply {
            text = "R"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(accentHex, 100f, accentHex)
            layoutParams = LinearLayout.LayoutParams(104, 104).apply { rightMargin = 24 }
        })

        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        nameCol.addView(TextView(this).apply {
            text = "Guest Reader"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        nameCol.addView(TextView(this).apply {
            text = "Level 1 • Starter Reader"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
        })
        profileTop.addView(nameCol)

        profileTop.addView(TextView(this).apply {
            text = "🔥 0d"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(20, 10, 20, 10)
            background = roundedBg(pillBgHex, 30f, strokeHex)
        })
        profileCard.addView(profileTop)

        val xpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 8)
        }
        xpRow.addView(TextView(this).apply {
            text = "XP Progress"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        xpRow.addView(TextView(this).apply {
            text = "0 / 500 XP"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        profileCard.addView(xpRow)

        profileCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 500
            progress = 15
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(accentHex))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(pillBgHex))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                14
            ).apply { bottomMargin = 24 }
        })

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 3f
        }
        statsRow.addView(createStatPill("Speed", "0 WPM", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Books", "8", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Today", "0m", pillBgHex, strokeHex, textMainHex, textSubHex))
        profileCard.addView(statsRow)
        root.addView(profileCard)

        // Continue Reading Card
        val continueCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(36, 28, 36, 28)
            background = roundedBg(accentHex, 28f, accentHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 32 }
            setOnClickListener {
                selectedPillarName = "Languages & Literature"
                selectedBookTitle = "Quick Start Guide"
                selectedBookContent = getSampleContent("Quick Start Guide")
                currentScreen = "READER"
                renderUI()
            }
        }
        val continueCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        continueCol.addView(TextView(this).apply {
            text = "Continue Reading"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        continueCol.addView(TextView(this).apply {
            text = "Quick Start Guide • Tap to read"
            textSize = 12f
            setTextColor(Color.parseColor("#F5E6D3"))
        })
        continueCard.addView(continueCol)
        continueCard.addView(TextView(this).apply {
            text = "→"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        root.addView(continueCard)

        root.addView(TextView(this).apply {
            text = "Explore 8 Pillars"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(4, 0, 0, 18)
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
                            setPadding(30, 30, 30, 30)
                            background = roundedBg(cardHex, 28f, strokeHex)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (j == 0) rightMargin = 10 else leftMargin = 10
                            }
                            setOnClickListener {
                                selectedPillarName = name
                                currentScreen = "PILLAR"
                                renderUI()
                            }
                        }

                        card.addView(TextView(this).apply {
                            text = icon
                            textSize = 26f
                            setPadding(0, 0, 0, 12)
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
                            text = "1 Starter Book"
                            textSize = 12f
                            setTextColor(Color.parseColor(accentHex))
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
    }

    private fun buildPillarScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        root.addView(TextView(this).apply {
            text = "Books in this Pillar"
            textSize = 14f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(4, 0, 0, 20)
        })

        val sampleBook = "$selectedPillarName — Starter Notes"
        val bookCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(36, 32, 36, 32)
            background = roundedBg(cardHex, 28f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 20 }
            setOnClickListener {
                selectedBookTitle = sampleBook
                selectedBookContent = getSampleContent(selectedPillarName)
                currentScreen = "READER"
                renderUI()
            }
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(this).apply {
            text = sampleBook
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        infoCol.addView(TextView(this).apply {
            text = "Offline Chapter • 2 min read"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(0, 6, 0, 0)
        })
        bookCard.addView(infoCol)

        bookCard.addView(TextView(this).apply {
            text = "Read"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(24, 12, 24, 12)
            background = roundedBg(accentHex, 20f, accentHex)
        })
        root.addView(bookCard)
    }

    private fun buildReaderScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!

        // Font Size Controls
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
        }

        controlsRow.addView(TextView(this).apply {
            text = "A-"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(28, 12, 28, 12)
            background = roundedBg(cardHex, 24f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = 16 }
            setOnClickListener {
                if (readerFontSize > 12f) {
                    readerFontSize -= 2f
                    renderUI()
                }
            }
        })

        controlsRow.addView(TextView(this).apply {
            text = "A+"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(28, 12, 28, 12)
            background = roundedBg(cardHex, 24f, strokeHex)
            setOnClickListener {
                if (readerFontSize < 26f) {
                    readerFontSize += 2f
                    renderUI()
                }
            }
        })
        root.addView(controlsRow)

        // Reading Paper Card
        val paper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 48)
            background = roundedBg(cardHex, 28f, strokeHex)
        }

        paper.addView(TextView(this).apply {
            text = selectedBookContent
            textSize = readerFontSize
            setLineSpacing(12f, 1.35f)
            setTextColor(Color.parseColor(textMainHex))
        })

        root.addView(paper)
    }

    private fun getSampleContent(topic: String): String {
        return """
$topic

Swagat hai RodiyaBuddy Reader mein!

Yeh aapka offline-first, eye-friendly reading page hai. Yahan aap bina internet aur bina aankhon par zor dale aaraam se padh sakte hain.

Features jo abhi active hain:
• Upar Sticky Top Bar se aap kabhi bhi Sepia aur Dark mode switch kar sakte hain.
• A- aur A+ buttons se text ka size apne hisaab se chhota-bada kar sakte hain.
• Left upar ← arrow se wapas Pillar list ya Home screen par ja sakte hain.

Agla Step:
Ab aap ismein apni local PDF, EPUB, ya TXT books import karke padh sakenge aur real-time WPM + XP tracking chalu ho jayegi.
        """.trimIndent()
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
            setPadding(14, 16, 14, 16)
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
