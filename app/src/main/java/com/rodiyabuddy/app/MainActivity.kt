package com.rodiyabuddy.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private val PICK_BOOK_CODE = 201
    private val PICK_RESTORE_CODE = 202

    private lateinit var storage: StorageManager
    private lateinit var dictionary: OfflineDictionary
    private lateinit var p2p: P2PSyncManager

    private val themeNames = listOf("Cream", "Sepia", "Mint", "Dark")
    private var currentScreen = "SPLASH" // SPLASH, HOME, PILLAR, READER, SYNC, PROFILES, ONLINE

    private var selectedPillarName = ""
    private var selectedBookFileName = ""
    private var selectedBookTitle = ""
    private var selectedBookContent = ""
    private var readerStartTime = 0L

    // Auto-scroll state
    private var isAutoScrolling = false
    private var autoScrollSpeed = 2
    private val scrollHandler = Handler(Looper.getMainLooper())
    private var activeScrollView: ScrollView? = null
    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (isAutoScrolling && currentScreen == "READER") {
                activeScrollView?.smoothScrollBy(0, autoScrollSpeed)
                scrollHandler.postDelayed(this, 40)
            }
        }
    }

    // P2P UI status
    private var syncStatusText = "Ready for offline P2P sync"

    // Online Decentralized Sync & Admin state
    private var onlineStatusText = "Tap 'Refresh' to load online library"
    private var onlineIndexJson: JSONObject? = null
    private var onlineIndexSha = ""
    private var onlineBooks: List<OnlineBookEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = StorageManager(this)
        dictionary = OfflineDictionary(this)
        p2p = P2PSyncManager(this)
        renderUI()

        scrollHandler.postDelayed({
            if (currentScreen == "SPLASH") {
                currentScreen = "HOME"
                renderUI()
            }
        }, 1400)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAutoScroll()
        p2p.stopAll()
    }

    private fun stopAutoScroll() {
        isAutoScrolling = false
        scrollHandler.removeCallbacks(autoScrollRunnable)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        stopAutoScroll()
        when (currentScreen) {
            "READER" -> {
                recordReadingTimeOnly()
                currentScreen = if (selectedPillarName.isNotEmpty()) "PILLAR" else "HOME"
                renderUI()
            }
            "PILLAR", "SYNC", "PROFILES", "ONLINE" -> {
                currentScreen = "HOME"
                renderUI()
            }
            else -> super.onBackPressed()
        }
    }

    private fun recordReadingTimeOnly() {
        if (readerStartTime > 0L) {
            val elapsedMin = ((System.currentTimeMillis() - readerStartTime) / 60000L).toInt()
            if (elapsedMin > 0) {
                val p = storage.getActiveProfile()
                p.minutesToday += elapsedMin
                storage.updateActiveProfile(p)
            }
            readerStartTime = 0L
        }
    }

    private fun getColors(): Map<String, String> {
        return when (themeNames[storage.getThemeIndex()]) {
            "Cream" -> mapOf(
                "bg" to "#FBF0D9", "card" to "#FFFDF8", "stroke" to "#E5D8BE",
                "textMain" to "#2C241B", "textSub" to "#70604E", "accent" to "#8B5E34",
                "pillBg" to "#F4E8CE", "lightBar" to "true"
            )
            "Sepia" -> mapOf(
                "bg" to "#F4ECD8", "card" to "#FCF7EC", "stroke" to "#DECFAF",
                "textMain" to "#2B2219", "textSub" to "#6E5D4A", "accent" to "#7C4D25",
                "pillBg" to "#EADFC6", "lightBar" to "true"
            )
            "Mint" -> mapOf(
                "bg" to "#E8F3E8", "card" to "#F5FAF5", "stroke" to "#C9DFCA",
                "textMain" to "#1E2D20", "textSub" to "#4F6652", "accent" to "#3A7243",
                "pillBg" to "#DCEADB", "lightBar" to "true"
            )
            else -> mapOf(
                "bg" to "#121212", "card" to "#1E1E1E", "stroke" to "#2E2E2E",
                "textMain" to "#ECECEC", "textSub" to "#9E9E9E", "accent" to "#D4A373",
                "pillBg" to "#282828", "lightBar" to "false"
            )
        }
    }

    private fun renderUI() {
        val c = getColors()
        val bgHex = c["bg"]!!
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val isLightBar = c["lightBar"] == "true"

        window.statusBarColor = Color.parseColor(bgHex)
        window.navigationBarColor = Color.parseColor(bgHex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = if (isLightBar) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(bgHex))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        if (currentScreen == "SPLASH") {
            buildSplashScreen(outer, c)
            setContentView(outer)
            return
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(36, 30, 36, 18)
            setBackgroundColor(Color.parseColor(bgHex))
        }

        if (currentScreen != "HOME") {
            topBar.addView(TextView(this).apply {
                text = "←"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                setPadding(0, 0, 26, 0)
                setOnClickListener { onBackPressed() }
            })
        }

        topBar.addView(TextView(this).apply {
            text = when (currentScreen) {
                "PILLAR" -> selectedPillarName
                "READER" -> selectedBookTitle
                "SYNC" -> "P2P Nearby Sync"
                "PROFILES" -> "Profiles & Backup"
                "ONLINE" -> "Online Library"
                else -> "RodiyaBuddy"
            }
            textSize = if (currentScreen == "HOME") 21f else 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        val themeIdx = storage.getThemeIndex()
        val themeEmoji = when (themeNames[themeIdx]) {
            "Cream" -> "📜"
            "Sepia" -> "☕"
            "Mint" -> "🌿"
            else -> "🌙"
        }
        topBar.addView(TextView(this).apply {
            text = "$themeEmoji ${themeNames[themeIdx]}"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(22, 12, 22, 12)
            background = roundedBg(cardHex, 40f, strokeHex)
            setOnClickListener {
                storage.setThemeIndex((themeIdx + 1) % themeNames.size)
                renderUI()
            }
        })
        outer.addView(topBar)

        outer.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(strokeHex))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2)
        })

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        activeScrollView = scrollView

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 26, 36, 60)
        }

        when (currentScreen) {
            "HOME" -> buildHomeScreen(body, c)
            "PILLAR" -> buildPillarScreen(body, c)
            "READER" -> buildReaderScreen(body, c)
            "SYNC" -> buildSyncScreen(body, c)
            "PROFILES" -> buildProfilesScreen(body, c)
            "ONLINE" -> buildOnlineScreen(body, c)
        }

        scrollView.addView(body)
        outer.addView(scrollView)
        setContentView(outer)
    }

    // ================= SPLASH / WELCOME SCREEN =================
    private fun buildSplashScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                currentScreen = "HOME"
                renderUI()
            }
        }

        val logoBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = roundedBg(cardHex, 48f, accentHex)
            layoutParams = LinearLayout.LayoutParams(220, 220).apply { bottomMargin = 36 }
        }
        logoBox.addView(TextView(this).apply {
            text = "📖\nR"
            textSize = 36f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            gravity = Gravity.CENTER
            setLineSpacing(-18f, 1.0f)
        })
        container.addView(logoBox)

        container.addView(TextView(this).apply {
            text = "RodiyaBuddy"
            textSize = 28f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        })

        container.addView(TextView(this).apply {
            text = "Welcome, ${profile.name}"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        })

        container.addView(TextView(this).apply {
            text = "Level ${profile.level} • 🔥 ${profile.streakDays}d streak"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(24, 10, 24, 10)
            background = roundedBg(cardHex, 30f, strokeHex)
        })

        container.addView(TextView(this).apply {
            text = "Tap anywhere to start"
            textSize = 11f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(0, 48, 0, 0)
        })

        root.addView(container)
    }

    // ================= HOME SCREEN =================
    private fun buildHomeScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!
        val pillBgHex = c["pillBg"]!!

        val profile = storage.getActiveProfile()
        val books = storage.getBooksForProfile(profile.id)

        val profileCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(34, 30, 34, 30)
            background = roundedBg(cardHex, 30f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 22 }
            setOnClickListener {
                currentScreen = "PROFILES"
                renderUI()
            }
        }

        val pTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pTop.addView(TextView(this).apply {
            text = profile.name.firstOrNull()?.uppercase() ?: "R"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedBg(accentHex, 100f, accentHex)
            layoutParams = LinearLayout.LayoutParams(96, 96).apply { rightMargin = 22 }
        })

        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        nameCol.addView(TextView(this).apply {
            text = profile.name
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        val badgeText = if (profile.isVerifiedContributor) "Verified Contributor" else "Level ${profile.level} • Reader"
        nameCol.addView(TextView(this).apply {
            text = "$badgeText • Tap to switch"
            textSize = 11f
            setTextColor(Color.parseColor(if (profile.isVerifiedContributor) accentHex else textSubHex))
        })
        pTop.addView(nameCol)

        pTop.addView(TextView(this).apply {
            text = "🔥 ${profile.streakDays}d"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(18, 8, 18, 8)
            background = roundedBg(pillBgHex, 28f, strokeHex)
        })
        profileCard.addView(pTop)

        val xpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 20, 0, 8)
        }
        xpRow.addView(TextView(this).apply {
            text = "Level ${profile.level} (${profile.xp} XP)"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        xpRow.addView(TextView(this).apply {
            text = "${profile.xpInLevel} / 500 XP"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        profileCard.addView(xpRow)

        profileCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 500
            progress = profile.xpInLevel.coerceAtLeast(15)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(accentHex))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(pillBgHex))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 14).apply { bottomMargin = 20 }
        })

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 3f
        }
        statsRow.addView(createStatPill("Speed", "${profile.lastWpm} WPM", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Books", "${books.size}", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Today", "${profile.minutesToday}m", pillBgHex, strokeHex, textMainHex, textSubHex))
        profileCard.addView(statsRow)
        root.addView(profileCard)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 3f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }
        actionsRow.addView(createActionChip("＋ Import", "TXT/EPUB/PDF", cardHex, accentHex, textSubHex) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/pdf", "application/epub+zip"))
            }
            startActivityForResult(intent, PICK_BOOK_CODE)
        })
        actionsRow.addView(createActionChip("📡 P2P Sync", "Wi-Fi / BT", cardHex, accentHex, textSubHex) {
            currentScreen = "SYNC"
            renderUI()
        })
        actionsRow.addView(createActionChip("📖 Dict", "${dictionary.totalWords()} words", cardHex, accentHex, textSubHex) {
            showDictionaryDialog()
        })
        root.addView(actionsRow)

        // Online Decentralized Library button on Home Screen
        root.addView(TextView(this).apply {
            text = "🌐 Online Decentralized Library"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22)
            background = roundedBg(accentHex, 22f, accentHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 22 }
            setOnClickListener {
                currentScreen = "ONLINE"
                renderUI()
            }
        })

        if (books.isNotEmpty()) {
            root.addView(TextView(this).apply {
                text = "${profile.name} Library (Top Rated)"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                setPadding(4, 0, 0, 12)
            })
            books.forEach { book ->
                val bookCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(28, 22, 28, 22)
                    background = roundedBg(cardHex, 22f, strokeHex)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 14 }
                    setOnClickListener {
                        selectedPillarName = ""
                        selectedBookFileName = book.fileName
                        selectedBookTitle = book.title
                        selectedBookContent = storage.readBookContent(profile.id, book.fileName)
                        currentScreen = "READER"
                        readerStartTime = System.currentTimeMillis()
                        renderUI()
                    }
                }
                val info = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                info.addView(TextView(this).apply {
                    text = book.title
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor(textMainHex))
                })
                val ratingStr = if (book.ratingCount > 0) "★ ${"%.1f".format(book.averageRating)} (${book.ratingCount})" else "Unrated"
                info.addView(TextView(this).apply {
                    text = "${book.pillar} • $ratingStr"
                    textSize = 11f
                    setTextColor(Color.parseColor(textSubHex))
                })
                bookCard.addView(info)

                bookCard.addView(TextView(this).apply {
                    text = "🗑"
                    textSize = 16f
                    setPadding(16, 8, 8, 8)
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Delete Book?")
                            .setMessage("Remove '${book.title}' from this profile?")
                            .setPositiveButton("Delete") { _, _ ->
                                storage.deleteBookFromProfile(profile.id, book.fileName)
                                renderUI()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                })
                root.addView(bookCard)
            }
        }

        root.addView(TextView(this).apply {
            text = "Explore 8 Pillars"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(4, 16, 0, 14)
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
                    ).apply { bottomMargin = 16 }
                }
                for (j in 0..1) {
                    if (i + j < pillars.length()) {
                        val name = pillars.getJSONObject(i + j).getString("name")
                        val icon = icons.getOrElse(i + j) { "📖" }
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(28, 26, 28, 26)
                            background = roundedBg(cardHex, 24f, strokeHex)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (j == 0) rightMargin = 8 else leftMargin = 8
                            }
                            setOnClickListener {
                                selectedPillarName = name
                                currentScreen = "PILLAR"
                                renderUI()
                            }
                        }
                        card.addView(TextView(this).apply { text = icon; textSize = 24f; setPadding(0, 0, 0, 10) })
                        card.addView(TextView(this).apply {
                            text = name
                            textSize = 13f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor(textMainHex))
                            maxLines = 2
                            minLines = 2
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

    // ================= PILLAR SCREEN =================
    private fun buildPillarScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val sampleTitle = "$selectedPillarName — Starter Notes"
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(32, 28, 32, 28)
            background = roundedBg(cardHex, 24f, strokeHex)
            setOnClickListener {
                selectedBookFileName = ""
                selectedBookTitle = sampleTitle
                selectedBookContent = "Swagat hai $selectedPillarName mein!\n\nAap is chapter ko aaram se padh sakte hain. Upar diye gaye Auto-Scroll, Dict, Font Size aur 4 Color Swatches ka use karein.\n\nBook poori hone par neeche Rating dekar +50 XP earn karein!"
                currentScreen = "READER"
                readerStartTime = System.currentTimeMillis()
                renderUI()
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply { text = sampleTitle; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
        col.addView(TextView(this).apply { text = "Offline Chapter • +50 XP"; textSize = 12f; setTextColor(Color.parseColor(textSubHex)) })
        card.addView(col)
        card.addView(TextView(this).apply {
            text = "Read"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(22, 10, 22, 10)
            background = roundedBg(accentHex, 18f, accentHex)
        })
        root.addView(card)
    }

    // ================= READER SCREEN =================
    private fun buildReaderScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val accentHex = c["accent"]!!

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
        }
        val swatches = listOf("#FBF0D9", "#F4ECD8", "#E8F3E8", "#121212")
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val activeTheme = storage.getThemeIndex()
        swatches.forEachIndexed { idx, hex ->
            swatchRow.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    setStroke(if (idx == activeTheme) 6 else 2, Color.parseColor(if (idx == activeTheme) accentHex else strokeHex))
                }
                layoutParams = LinearLayout.LayoutParams(56, 56).apply { rightMargin = 14 }
                setOnClickListener { storage.setThemeIndex(idx); renderUI() }
            })
        }
        controls.addView(swatchRow)

        val currentFont = storage.getFontSize()
        controls.addView(smallBtn("A-", cardHex, strokeHex, textMainHex) {
            if (currentFont > 12f) { storage.setFontSize(currentFont - 2f); renderUI() }
        })
        controls.addView(smallBtn("A+", cardHex, strokeHex, textMainHex) {
            if (currentFont < 28f) { storage.setFontSize(currentFont + 2f); renderUI() }
        })
        root.addView(controls)

        val toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 20 }
        }
        toolRow.addView(TextView(this).apply {
            text = if (isAutoScrolling) "⏸ Stop Scroll" else "▶ Auto-Scroll"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAutoScrolling) "#FFFFFF" else textMainHex))
            setPadding(24, 12, 24, 12)
            background = roundedBg(if (isAutoScrolling) accentHex else cardHex, 24f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 10 }
            gravity = Gravity.CENTER
            setOnClickListener {
                if (isAutoScrolling) {
                    stopAutoScroll()
                } else {
                    isAutoScrolling = true
                    scrollHandler.post(autoScrollRunnable)
                }
                renderUI()
            }
        })
        toolRow.addView(TextView(this).apply {
            text = "📖 Dictionary"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(24, 12, 24, 12)
            background = roundedBg(cardHex, 24f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 10 }
            gravity = Gravity.CENTER
            setOnClickListener { showDictionaryDialog() }
        })
        root.addView(toolRow)

        val paper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 36, 36, 44)
            background = roundedBg(cardHex, 26f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 26 }
        }
        paper.addView(TextView(this).apply {
            text = selectedBookContent
            textSize = currentFont
            setLineSpacing(12f, 1.38f)
            setTextColor(Color.parseColor(textMainHex))
        })
        root.addView(paper)

        root.addView(TextView(this).apply {
            text = "✓ Finish & Rate Book (+50 XP)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 26, 0, 26)
            background = roundedBg(accentHex, 26f, accentHex)
            setOnClickListener { showRatingDialog() }
        })
    }

    // ================= P2P NEARBY SYNC SCREEN =================
    private fun buildSyncScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()
        val books = storage.getBooksForProfile(profile.id)

        root.addView(TextView(this).apply {
            text = "Status: $syncStatusText"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(24, 20, 24, 20)
            background = roundedBg(cardHex, 20f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 20 }
        })

        val recCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
            background = roundedBg(cardHex, 24f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 20 }
        }
        recCard.addView(TextView(this).apply { text = "Receive Books Offline"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); setPadding(0, 0, 0, 12) })

        val onReceive: (JSONObject) -> Unit = { json ->
            val hash = json.optString("contentHash", "")
            val senderXp = json.optInt("senderXp", 0)
            val fileName = json.optString("fileName", "shared_${System.currentTimeMillis()}.txt")
            val pillar = json.optString("pillar", "Shared")
            val content = json.optString("content", "")
            val status = if (senderXp >= 500) "pending" else "local"

            if (!storage.getBlockedHashes().contains(hash) && content.isNotBlank()) {
                storage.addBookToProfile(profile.id, fileName, content, pillar, hash, status)
                runOnUiThread {
                    syncStatusText = "Received: $fileName"
                    Toast.makeText(this@MainActivity, "Book received: $fileName", Toast.LENGTH_SHORT).show()
                    renderUI()
                }
            }
        }

        recCard.addView(TextView(this).apply {
            text = "▶ Start Wi-Fi / Hotspot Receiver"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(accentHex, 20f, accentHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
            setOnClickListener {
                p2p.startWifiReceiver(onReceive) { msg ->
                    runOnUiThread { syncStatusText = msg; renderUI() }
                }
                p2p.startWifiDiscovery { name, host ->
                    runOnUiThread { syncStatusText = "Found peer: $name ($host)"; renderUI() }
                }
            }
        })
        recCard.addView(TextView(this).apply {
            text = "▶ Start Bluetooth Receiver"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(cardHex, 20f, accentHex)
            setOnClickListener {
                p2p.startBluetoothReceiver(onReceive) { msg ->
                    runOnUiThread { syncStatusText = msg; renderUI() }
                }
            }
        })
        root.addView(recCard)

        root.addView(TextView(this).apply {
            text = if (profile.isVerifiedContributor) {
                "Online Status: Verified (${profile.xp} XP). Books enter 72h review queue before auto-live."
            } else {
                "Online Gate: ${500 - profile.xp} more XP needed for public online publishing (Local P2P always open)."
            }
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(8, 0, 8, 16)
        })

        if (books.isNotEmpty()) {
            val firstBook = books.first()
            root.addView(TextView(this).apply {
                text = "Send '${firstBook.title}' via Wi-Fi IP"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(accentHex))
                setPadding(24, 20, 24, 20)
                background = roundedBg(cardHex, 20f, accentHex)
                gravity = Gravity.CENTER
                setOnClickListener {
                    val input = EditText(this@MainActivity).apply { hint = "Enter peer IP (e.g. 192.168.43.1)" }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Send via Local Wi-Fi")
                        .setView(input)
                        .setPositiveButton("Send") { _, _ ->
                            val ip = input.text.toString().trim()
                            val content = storage.readBookContent(profile.id, firstBook.fileName)
                            val payload = p2p.buildBookPayload(profile.name, firstBook.fileName, firstBook.pillar, content, profile.xp)
                            p2p.sendOverWifi(ip, payload) { _, msg ->
                                runOnUiThread { syncStatusText = msg; renderUI() }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            })
        }
    }

    // ================= PROFILES & .RODIYA BACKUP SCREEN =================
    private fun buildProfilesScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val activeId = storage.getActiveProfileId()
        storage.getProfiles().forEach { p ->
            val isActive = p.id == activeId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(28, 24, 28, 24)
                background = roundedBg(cardHex, 22f, if (isActive) accentHex else strokeHex)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
                setOnClickListener {
                    storage.setActiveProfileId(p.id)
                    Toast.makeText(this@MainActivity, "Switched to ${p.name}", Toast.LENGTH_SHORT).show()
                    currentScreen = "HOME"
                    renderUI()
                }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = if (isActive) "${p.name} (Active)" else p.name
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
            })
            col.addView(TextView(this).apply {
                text = "Level ${p.level} • ${p.xp} XP • ${p.streakDays}d streak"
                textSize = 11f
                setTextColor(Color.parseColor(textSubHex))
            })
            card.addView(col)

            if (!isActive) {
                card.addView(TextView(this).apply {
                    text = "🗑"
                    textSize = 16f
                    setPadding(16, 8, 8, 8)
                    setOnClickListener {
                        storage.deleteProfile(p.id)
                        renderUI()
                    }
                })
            }
            root.addView(card)
        }

        root.addView(TextView(this).apply {
            text = "＋ Create New Profile"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22)
            background = roundedBg(accentHex, 22f, accentHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8; bottomMargin = 20 }
            setOnClickListener {
                val input = EditText(this@MainActivity).apply { hint = "Profile name" }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("New Profile")
                    .setView(input)
                    .setPositiveButton("Create") { _, _ ->
                        storage.createProfile(input.text.toString())
                        renderUI()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        })

        root.addView(TextView(this).apply {
            text = "💾 Export All Profiles (.rodiya)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(cardHex, 20f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
            setOnClickListener {
                try {
                    val file = storage.exportAllProfilesToRodiya()
                    Toast.makeText(this@MainActivity, "Saved: Downloads/RodiyaBuddy/${file.name}", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Backup error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        })
        root.addView(TextView(this).apply {
            text = "📂 Restore Backup (.rodiya)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(cardHex, 20f, accentHex)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(intent, PICK_RESTORE_CODE)
            }
        })

        val hasAdminToken = getSharedPreferences("RodiyaAdmin", MODE_PRIVATE).getString("gh_token", "")?.isNotEmpty() == true
        root.addView(TextView(this).apply {
            text = if (hasAdminToken) "🛡 Admin Mode: Active (Tap to manage)" else "🛡 Admin Mode (GitHub Token)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(if (hasAdminToken) accentHex else textMainHex))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(cardHex, 20f, if (hasAdminToken) accentHex else strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 16 }
            setOnClickListener {
                val input = EditText(this@MainActivity).apply {
                    hint = "Paste GitHub Fine-Grained Token"
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Admin Setup (Only This Device)")
                    .setMessage("Yeh token sirf is phone mein locally save hoga. Code mein nahi jayega.")
                    .setView(input)
                    .setPositiveButton("Save Token") { _, _ ->
                        val token = input.text.toString().trim()
                        if (token.isNotEmpty()) {
                            getSharedPreferences("RodiyaAdmin", MODE_PRIVATE)
                                .edit().putString("gh_token", token).apply()
                            Toast.makeText(this@MainActivity, "Admin Mode Enabled!", Toast.LENGTH_SHORT).show()
                            renderUI()
                        }
                    }
                    .setNegativeButton("Clear Token") { _, _ ->
                        getSharedPreferences("RodiyaAdmin", MODE_PRIVATE)
                            .edit().remove("gh_token").apply()
                        Toast.makeText(this@MainActivity, "Admin Mode Cleared", Toast.LENGTH_SHORT).show()
                        renderUI()
                    }
                    .show()
            }
        })
    }

    // ================= ONLINE DECENTRALIZED LIBRARY & ADMIN =================
    private fun buildOnlineScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()
        val isAdmin = OnlineSyncManager.getAdminToken(this).isNotEmpty()

        root.addView(TextView(this).apply {
            text = onlineStatusText
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(24, 18, 24, 18)
            background = roundedBg(cardHex, 20f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
        })

        root.addView(TextView(this).apply {
            text = "🔄 Refresh Online Index"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(accentHex, 20f, accentHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 20 }
            setOnClickListener {
                onlineStatusText = "Fetching index.json from GitHub..."
                renderUI()
                OnlineSyncManager.fetchIndex { ok, json, sha, err ->
                    runOnUiThread {
                        if (ok && json != null) {
                            onlineIndexJson = json
                            onlineIndexSha = sha
                            onlineBooks = OnlineSyncManager.parseBooks(json)
                            onlineStatusText = "Loaded ${onlineBooks.size} books" + if (isAdmin) " (Admin Mode ON)" else ""
                        } else {
                            onlineStatusText = "Error: $err"
                        }
                        renderUI()
                    }
                }
            }
        })

        if (onlineBooks.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "Abhi koi online book load nahi hui hai. Upar Refresh dabayein."
                textSize = 13f
                setTextColor(Color.parseColor(textSubHex))
                gravity = Gravity.CENTER
                setPadding(16, 24, 16, 24)
            })
            return
        }

        val visibleBooks = if (isAdmin) onlineBooks else onlineBooks.filter { it.status == "approved" }

        visibleBooks.forEach { entry ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(26, 22, 26, 22)
                background = roundedBg(cardHex, 22f, if (entry.status == "pending") accentHex else strokeHex)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }

            card.addView(TextView(this).apply {
                text = entry.title
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
            })
            card.addView(TextView(this).apply {
                text = "${entry.pillar} • Status: ${entry.status.uppercase()} • XP: ${entry.senderXp}"
                textSize = 11f
                setTextColor(Color.parseColor(textSubHex))
                setPadding(0, 4, 0, 14)
            })

            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            if (entry.rawUrl.isNotBlank()) {
                btnRow.addView(smallBtn("⬇ Download", cardHex, accentHex, accentHex) {
                    Toast.makeText(this@MainActivity, "Downloading ${entry.title}...", Toast.LENGTH_SHORT).show()
                    OnlineSyncManager.downloadBookText(entry.rawUrl) { ok, text, err ->
                        runOnUiThread {
                            if (ok) {
                                storage.addBookToProfile(profile.id, entry.fileName, text, entry.pillar, entry.contentHash, "approved")
                                Toast.makeText(this@MainActivity, "Saved to ${profile.name} library!", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this@MainActivity, "Download error: $err", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                })
            }

            if (isAdmin && onlineIndexJson != null) {
                if (entry.status != "approved") {
                    btnRow.addView(smallBtn("✓ Approve", accentHex, accentHex, "#FFFFFF") {
                        adminChangeBookStatus(entry.id, "approved", "Approve ${entry.title}")
                    })
                }
                btnRow.addView(smallBtn("✕ Block", cardHex, "#B00020", "#B00020") {
                    adminBlockBookHash(entry.contentHash, "Block ${entry.title}")
                })
            }

            card.addView(btnRow)
            root.addView(card)
        }
    }

    private fun adminChangeBookStatus(bookId: String, newStatus: String, msg: String) {
        val json = onlineIndexJson ?: return
        val arr = json.optJSONArray("books") ?: return
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("id") == bookId) {
                obj.put("status", newStatus)
                break
            }
        }
        OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, msg) { ok, res ->
            runOnUiThread {
                Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show()
                if (ok) {
                    onlineBooks = OnlineSyncManager.parseBooks(json)
                    renderUI()
                }
            }
        }
    }

    private fun adminBlockBookHash(hash: String, msg: String) {
        val json = onlineIndexJson ?: return
        val blocked = json.optJSONArray("blockedHashes") ?: JSONArray()
        blocked.put(hash)
        json.put("blockedHashes", blocked)
        OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, msg) { ok, res ->
            runOnUiThread {
                Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show()
                if (ok) {
                    onlineBooks = OnlineSyncManager.parseBooks(json)
                    renderUI()
                }
            }
        }
    }

    // ================= DIALOGS =================
    private fun showDictionaryDialog() {
        val input = EditText(this@MainActivity).apply { hint = "Type English word (e.g. focus, wisdom)" }
        AlertDialog.Builder(this@MainActivity)
            .setTitle("Offline Dictionary")
            .setView(input)
            .setPositiveButton("Search") { _, _ ->
                val word = input.text.toString()
                val meaning = dictionary.lookup(word)
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(word.ifBlank { "Dictionary" })
                    .setMessage(meaning)
                    .setPositiveButton("OK", null)
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showRatingDialog() {
        val ratings = arrayOf("⭐ 1 Star", "⭐⭐ 2 Stars", "⭐⭐⭐ 3 Stars", "⭐⭐⭐⭐ 4 Stars", "⭐⭐⭐⭐⭐ 5 Stars")
        AlertDialog.Builder(this@MainActivity)
            .setTitle("Rate this Book (+50 XP)")
            .setItems(ratings) { _, which ->
                val stars = which + 1
                val profile = storage.getActiveProfile()
                val elapsedSec = ((System.currentTimeMillis() - readerStartTime) / 1000L).coerceAtLeast(1L)
                val wordCount = selectedBookContent.split("\\s+".toRegex()).size
                profile.lastWpm = ((wordCount * 60) / elapsedSec.toInt()).coerceIn(60, 600)
                profile.minutesToday += (elapsedSec / 60L).toInt()
                profile.xp += 50
                val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())
                if (profile.lastReadDate != today) {
                    profile.streakDays += 1
                    profile.lastReadDate = today
                }
                storage.updateActiveProfile(profile)

                if (selectedBookFileName.isNotEmpty()) {
                    storage.rateBook(profile, selectedBookFileName, stars)
                }
                stopAutoScroll()
                readerStartTime = 0L
                Toast.makeText(this@MainActivity, "Rated $stars★ • +50 XP earned!", Toast.LENGTH_SHORT).show()
                currentScreen = "HOME"
                renderUI()
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    // ================= ACTIVITY RESULTS =================
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri: Uri = data?.data ?: return

        try {
            if (requestCode == PICK_BOOK_CODE) {
                val fileName = getFileName(uri) ?: "Book_${System.currentTimeMillis()}.txt"
                val lower = fileName.lowercase()
                val profile = storage.getActiveProfile()

                when {
                    lower.endsWith(".epub") -> {
                        val text = BookParser.extractEpubText(this, uri)
                        val hash = p2p.sha256(text)
                        storage.addBookToProfile(profile.id, fileName, text, "EPUB", hash, "approved")
                        Toast.makeText(this, "EPUB saved to ${profile.name} library!", Toast.LENGTH_SHORT).show()
                        renderUI()
                    }
                    lower.endsWith(".pdf") -> {
                        val destDir = storage.getProfileBooksDir(profile.id)
                        val saved = BookParser.copyPdfToProfile(this, uri, destDir, fileName)
                        if (saved != null) {
                            storage.addBookToProfile(profile.id, fileName, "PDF_FILE:${saved.absolutePath}", "PDF", p2p.sha256(fileName), "approved")
                            Toast.makeText(this, "PDF saved! Tap to open.", Toast.LENGTH_SHORT).show()
                            renderUI()
                        }
                    }
                    else -> {
                        val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        if (content.isNotBlank()) {
                            val hash = p2p.sha256(content)
                            storage.addBookToProfile(profile.id, fileName, content, "Imported", hash, "approved")
                            Toast.makeText(this, "Book saved to ${profile.name} library!", Toast.LENGTH_SHORT).show()
                            renderUI()
                        }
                    }
                }
            } else if (requestCode == PICK_RESTORE_CODE) {
                val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                if (content.isNotBlank()) {
                    val ok = storage.restoreAllProfilesFromRodiya(content)
                    Toast.makeText(this, if (ok) "All profiles restored!" else "Invalid .rodiya file", Toast.LENGTH_LONG).show()
                    currentScreen = "HOME"
                    renderUI()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "File error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun getFileName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx != -1) return cursor.getString(idx)
            }
        }
        return null
    }

    // ================= UI HELPERS =================
    private fun createStatPill(label: String, value: String, bgHex: String, strokeHex: String, textMainHex: String, textSubHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 14, 12, 14)
            background = roundedBg(bgHex, 18f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(5, 0, 5, 0) }
            addView(TextView(this@MainActivity).apply { text = value; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); gravity = Gravity.CENTER })
            addView(TextView(this@MainActivity).apply { text = label; textSize = 10f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER })
        }
    }

    private fun createActionChip(title: String, sub: String, cardHex: String, accentHex: String, textSubHex: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(12, 20, 12, 20)
            background = roundedBg(cardHex, 20f, accentHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(6, 0, 6, 0) }
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply { text = title; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(accentHex)); gravity = Gravity.CENTER })
            addView(TextView(this@MainActivity).apply { text = sub; textSize = 10f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER })
        }
    }

    private fun smallBtn(label: String, bgHex: String, strokeHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textHex))
            setPadding(22, 10, 22, 10)
            background = roundedBg(bgHex, 22f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = 10 }
            setOnClickListener { onClick() }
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
