package com.rodiyabuddy.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    private val PICK_BOOK_CODE = 201
    private val PICK_RESTORE_CODE = 202
    private val BT_PERMISSION_CODE = 301

    private lateinit var storage: StorageManager
    private lateinit var dictionary: OfflineDictionary
    private lateinit var p2p: P2PSyncManager

    private val themeNames = listOf("Cream", "Sepia", "Mint", "Dark")
    private var currentScreen = "SPLASH" // SPLASH, SETUP, HOME, PILLAR, READER, SYNC, PROFILES, ONLINE

    private var selectedPillarName = ""
    private var selectedBookFileName = ""
    private var selectedBookTitle = ""
    private var selectedBookContent = ""
    private var readerStartTime = 0L

    // PDF Renderer state
    private var pdfRenderer: PdfRenderer? = null
    private var pdfFd: ParcelFileDescriptor? = null
    private var pdfPageIndex = 0
    private var pdfPageCount = 0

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

    // P2P Online/Offline & Nearby Peers (No IP needed)
    private var isP2POnline = false
    private var syncStatusText = "Offline — tap 'Go Online' to discover nearby readers"
    private val discoveredPeers = mutableMapOf<String, NearbyPeer>()

    // Online Decentralized Sync & Admin state
    private var onlineStatusText = "Tap 'Refresh' to load online library"
    private var onlineIndexJson: JSONObject? = null
    private var onlineIndexSha = ""
    private var onlineBooks: List<OnlineBookEntry> = emptyList()

    // Hidden 5-tap Admin trigger
    private var adminTapCount = 0
    private var lastAdminTapTime = 0L

    // Pending import context
    private var pendingImportPillar = ""

    private val pillarList = listOf(
        "Languages & Literature",
        "Mathematics & Logic",
        "Natural Sciences",
        "Social Sciences & Humanities",
        "Technology & Engineering",
        "Arts, Design & Creativity",
        "Health & Wellness",
        "General Knowledge & GK"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = StorageManager(this)
        dictionary = OfflineDictionary(this)
        p2p = P2PSyncManager(this)
        renderUI()

        scrollHandler.postDelayed({
            if (currentScreen == "SPLASH") {
                currentScreen = if (storage.hasCompletedInitialSetup()) "HOME" else "SETUP"
                renderUI()
            }
        }, 1200)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAutoScroll()
        closePdfRenderer()
        p2p.stopAll()
    }

    private fun closePdfRenderer() {
        try { pdfRenderer?.close() } catch (_: Exception) {}
        try { pdfFd?.close() } catch (_: Exception) {}
        pdfRenderer = null
        pdfFd = null
        pdfPageIndex = 0
        pdfPageCount = 0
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
                closePdfRenderer()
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

        if (currentScreen != "HOME" && currentScreen != "SETUP") {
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
                "SETUP" -> "Create Your Profile"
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
            setOnClickListener {
                if (currentScreen == "PROFILES") {
                    val now = System.currentTimeMillis()
                    if (now - lastAdminTapTime < 1500L) adminTapCount++ else adminTapCount = 1
                    lastAdminTapTime = now
                    if (adminTapCount >= 5) {
                        adminTapCount = 0
                        showAdminTokenDialog()
                    }
                }
            }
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
            "SETUP" -> buildSetupScreen(body, c)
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

    // ================= SPLASH SCREEN =================
    private fun buildSplashScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val hasSetup = storage.hasCompletedInitialSetup()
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
                currentScreen = if (hasSetup) "HOME" else "SETUP"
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
            text = if (hasSetup) "Welcome, ${profile.name}" else "Welcome! Setup your profile"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        })

        if (hasSetup) {
            container.addView(TextView(this).apply {
                text = "Level ${profile.level}/12 • 🔥 ${profile.streakDays}d streak"
                textSize = 12f
                setTextColor(Color.parseColor(textSubHex))
                setPadding(24, 10, 24, 10)
                background = roundedBg(cardHex, 30f, strokeHex)
            })
        }

        root.addView(container)
    }

    // ================= FIRST-TIME SETUP SCREEN =================
    private fun buildSetupScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        root.addView(TextView(this).apply {
            text = "Apna offline profile banayein. Yeh details sirf aapke phone mein safe rahengi."
            textSize = 13f
            setTextColor(Color.parseColor(textSubHex))
            setPadding(0, 0, 0, 20)
        })

        val nameInput = EditText(this).apply { hint = "Full Name (e.g. Ramveer)" }
        val dobInput = EditText(this).apply { hint = "Date of Birth (e.g. 01/02/2005)" }
        val classInput = EditText(this).apply { hint = "Class / Exam (e.g. 12th / B.Sc)" }
        val mobileInput = EditText(this).apply { hint = "Mobile Number (optional)" }

        listOf(nameInput, dobInput, classInput, mobileInput).forEach { field ->
            field.setPadding(26, 22, 26, 22)
            field.background = roundedBg(cardHex, 20f, strokeHex)
            field.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
            root.addView(field)
        }

        root.addView(TextView(this).apply {
            text = "Save Profile & Start Reading"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
            background = roundedBg(accentHex, 24f, accentHex)
            setOnClickListener {
                val n = nameInput.text.toString().trim()
                if (n.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Kripya apna naam likhein", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                storage.createProfile(
                    name = n,
                    dob = dobInput.text.toString().trim(),
                    userClass = classInput.text.toString().trim(),
                    mobile = mobileInput.text.toString().trim(),
                    makeActive = true
                )
                currentScreen = "HOME"
                renderUI()
            }
        })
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
        val isAdmin = OnlineSyncManager.getAdminToken(this).isNotEmpty()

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
            text = profile.name + if (isAdmin) " 🛡" else ""
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
        })
        val subBadge = buildString {
            append(if (profile.isVerifiedContributor) "Verified Contributor" else "Reader")
            if (profile.userClass.isNotBlank()) append(" • ${profile.userClass}")
            if (isAdmin) append(" • Admin")
        }
        nameCol.addView(TextView(this).apply {
            text = subBadge
            textSize = 11f
            setTextColor(Color.parseColor(if (profile.isVerifiedContributor || isAdmin) accentHex else textSubHex))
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
            text = "Level ${profile.level} / 12 (${profile.xp} XP)"
            textSize = 12f
            setTextColor(Color.parseColor(textSubHex))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        xpRow.addView(TextView(this).apply {
            text = if (profile.level >= 12) "MAX" else "${profile.xpInLevel} / 500 XP"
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
            pendingImportPillar = ""
            launchBookPicker()
        })
        actionsRow.addView(createActionChip("📡 P2P Sync", if (isP2POnline) "Online ●" else "Offline ○", cardHex, accentHex, textSubHex) {
            currentScreen = "SYNC"
            renderUI()
        })
        actionsRow.addView(createActionChip("📖 Dict", "${dictionary.totalWords()} words", cardHex, accentHex, textSubHex) {
            showDictionaryDialog()
        })
        root.addView(actionsRow)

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
                text = "${profile.name} Library"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                setPadding(4, 0, 0, 12)
            })
            books.forEach { book ->
                root.addView(buildBookRowCard(profile.id, book, cardHex, strokeHex, textMainHex, textSubHex, accentHex))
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
        var i = 0
        while (i < pillarList.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 2f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 16 }
            }
            for (j in 0..1) {
                if (i + j < pillarList.size) {
                    val name = pillarList[i + j]
                    val icon = icons.getOrElse(i + j) { "📖" }
                    val count = books.count { it.pillar.equals(name, ignoreCase = true) }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(28, 24, 28, 24)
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
                    card.addView(TextView(this).apply { text = icon; textSize = 24f; setPadding(0, 0, 0, 8) })
                    card.addView(TextView(this).apply {
                        text = name
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.parseColor(textMainHex))
                        maxLines = 2
                        minLines = 2
                    })
                    card.addView(TextView(this).apply {
                        text = "$count books"
                        textSize = 10f
                        setTextColor(Color.parseColor(textSubHex))
                    })
                    row.addView(card)
                }
            }
            root.addView(row)
            i += 2
        }
    }

    private fun buildBookRowCard(
        profileId: String,
        book: BookMeta,
        cardHex: String,
        strokeHex: String,
        textMainHex: String,
        textSubHex: String,
        accentHex: String
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(28, 22, 28, 22)
            background = roundedBg(cardHex, 22f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            setOnClickListener {
                openBookInReader(profileId, book)
            }
            val info = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this@MainActivity).apply {
                text = book.title
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
            })
            val ratingStr = if (book.ratingCount > 0) "★ ${"%.1f".format(book.averageRating)}" else "Unrated"
            info.addView(TextView(this@MainActivity).apply {
                text = "Lvl ${book.safeLevel}/12 • ${book.pillar} • $ratingStr"
                textSize = 11f
                setTextColor(Color.parseColor(accentHex))
            })
            addView(info)

            addView(TextView(this@MainActivity).apply {
                text = "🗑"
                textSize = 16f
                setPadding(16, 8, 8, 8)
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete Book?")
                        .setMessage("Remove '${book.title}' from this profile?")
                        .setPositiveButton("Delete") { _, _ ->
                            storage.deleteBookFromProfile(profileId, book.fileName)
                            renderUI()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            })
        }
    }

    private fun openBookInReader(profileId: String, book: BookMeta) {
        closePdfRenderer()
        selectedBookFileName = book.fileName
        selectedBookTitle = book.title
        selectedBookContent = storage.readBookContent(profileId, book.fileName)

        if (selectedBookContent.startsWith("PDF_FILE:")) {
            val path = selectedBookContent.removePrefix("PDF_FILE:").trim()
            val file = File(path)
            if (file.exists()) {
                try {
                    pdfFd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    pdfRenderer = PdfRenderer(pdfFd!!)
                    pdfPageCount = pdfRenderer!!.pageCount
                    pdfPageIndex = 0
                } catch (e: Exception) {
                    Toast.makeText(this, "PDF open error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        currentScreen = "READER"
        readerStartTime = System.currentTimeMillis()
        renderUI()
    }

    // ================= PILLAR SCREEN =================
    private fun buildPillarScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()
        val pillarBooks = storage.getBooksForProfile(profile.id)
            .filter { it.pillar.equals(selectedPillarName, ignoreCase = true) }

        // Add Book button right inside every Category
        root.addView(TextView(this).apply {
            text = "＋ Add Book to $selectedPillarName"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22)
            background = roundedBg(accentHex, 22f, accentHex)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 20 }
            setOnClickListener {
                pendingImportPillar = selectedPillarName
                launchBookPicker()
            }
        })

        if (pillarBooks.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "Is category mein abhi koi book nahi hai. Upar se TXT/EPUB/PDF add karein."
                textSize = 13f
                setTextColor(Color.parseColor(textSubHex))
                gravity = Gravity.CENTER
                setPadding(16, 20, 16, 20)
            })
        } else {
            pillarBooks.forEach { book ->
                root.addView(buildBookRowCard(profile.id, book, cardHex, strokeHex, textMainHex, textSubHex, accentHex))
            }
        }
    }

    // ================= READER SCREEN (TXT + EPUB + IN-APP PDF) =================
    private fun buildReaderScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val accentHex = c["accent"]!!

        if (pdfRenderer != null && pdfPageCount > 0) {
            val navRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 16 }
            }
            navRow.addView(smallBtn("← Prev", cardHex, strokeHex, textMainHex) {
                if (pdfPageIndex > 0) { pdfPageIndex--; renderUI() }
            })
            navRow.addView(TextView(this).apply {
                text = "Page ${pdfPageIndex + 1} / $pdfPageCount"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(textMainHex))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            navRow.addView(smallBtn("Next →", cardHex, strokeHex, textMainHex) {
                if (pdfPageIndex < pdfPageCount - 1) { pdfPageIndex++; renderUI() }
            })
            root.addView(navRow)

            val page = pdfRenderer!!.openPage(pdfPageIndex)
            val width = (resources.displayMetrics.widthPixels - 80).coerceAtLeast(400)
            val height = (width * page.height) / page.width
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()

            root.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                adjustViewBounds = true
                setBackgroundColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 24 }
            })

            root.addView(TextView(this).apply {
                text = "✓ Finish & Rate PDF (+50 XP)"
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, 26, 0, 26)
                background = roundedBg(accentHex, 26f, accentHex)
                setOnClickListener { showRatingDialog() }
            })
            return
        }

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
                if (isAutoScrolling) stopAutoScroll() else {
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

    // ================= P2P SYNC (NO IP + ONLINE/OFFLINE TOGGLE) =================
    @SuppressLint("MissingPermission")
    private fun buildSyncScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()
        val books = storage.getBooksForProfile(profile.id)

        root.addView(TextView(this).apply {
            text = syncStatusText
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(24, 20, 24, 20)
            background = roundedBg(cardHex, 20f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
        })

        val onReceive: (JSONObject) -> Unit = { json ->
            val hash = json.optString("contentHash", "")
            val senderXp = json.optInt("senderXp", 0)
            val fileName = json.optString("fileName", "shared_${System.currentTimeMillis()}.txt")
            val pillar = json.optString("pillar", "General Knowledge & GK")
            val content = json.optString("content", "")
            val bLevel = json.optInt("bookLevel", 1)
            val status = if (senderXp >= 500) "pending" else "local"

            if (!storage.getBlockedHashes().contains(hash) && content.isNotBlank()) {
                storage.addBookToProfile(profile.id, fileName, content, pillar, hash, status, bLevel)
                runOnUiThread {
                    syncStatusText = "Received: $fileName"
                    Toast.makeText(this@MainActivity, "Book received: $fileName", Toast.LENGTH_SHORT).show()
                    renderUI()
                }
            }
        }

        // Go Online / Go Offline Master Toggle
        root.addView(TextView(this).apply {
            text = if (isP2POnline) "○ Go Offline (Hide Profile)" else "● Go Online (Wi-Fi + Broadcast Profile)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22)
            background = roundedBg(if (isP2POnline) "#7A2E2E" else accentHex, 22f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
            setOnClickListener {
                if (isP2POnline) {
                    p2p.stopAll()
                    isP2POnline = false
                    discoveredPeers.clear()
                    syncStatusText = "Offline — profile hidden"
                } else {
                    isP2POnline = true
                    p2p.goOnlineWifi(
                        profile = profile,
                        onReceiveBook = onReceive,
                        onPeerFound = { peer ->
                            runOnUiThread {
                                discoveredPeers[peer.id] = peer
                                syncStatusText = "Online • Found ${discoveredPeers.size} nearby reader(s)"
                                renderUI()
                            }
                        },
                        onStatus = { msg -> runOnUiThread { syncStatusText = msg; renderUI() } }
                    )
                }
                renderUI()
            }
        })

        // Nearby Wi-Fi Profiles List (Tap to Send — No IP typing!)
        root.addView(TextView(this).apply {
            text = "Nearby Readers (Tap to Send)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            setPadding(4, 6, 0, 10)
        })
        if (discoveredPeers.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "Abhi aas-paas koi Wi-Fi reader online nahi dikha."
                textSize = 12f
                setTextColor(Color.parseColor(textSubHex))
                setPadding(4, 0, 4, 16)
            })
        } else {
            discoveredPeers.values.forEach { peer ->
                root.addView(TextView(this).apply {
                    text = "👤 ${peer.displayName} • Level ${peer.level} (${peer.xp} XP) — Tap to Send"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor(textMainHex))
                    setPadding(24, 20, 24, 20)
                    background = roundedBg(cardHex, 20f, accentHex)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
                    setOnClickListener {
                        if (books.isEmpty()) {
                            Toast.makeText(this@MainActivity, "Pehle ek book import karein", Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        val firstBook = books.first()
                        val content = storage.readBookContent(profile.id, firstBook.fileName)
                        val payload = p2p.buildBookPayload(profile.name, firstBook.fileName, firstBook.pillar, content, profile.xp, firstBook.safeLevel)
                        p2p.sendToPeer(peer, payload) { _, msg ->
                            runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() }
                        }
                    }
                })
            }
        }

        // Bluetooth Section (with Android 12+ Runtime Permission)
        root.addView(TextView(this).apply {
            text = "🔵 Start Bluetooth Receiver"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textMainHex))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            background = roundedBg(cardHex, 20f, accentHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 12; bottomMargin = 12 }
            setOnClickListener {
                if (ensureBluetoothPermissions()) {
                    p2p.startBluetoothReceiver(onReceive) { msg ->
                        runOnUiThread { syncStatusText = msg; renderUI() }
                    }
                }
            }
        })

        if (hasBluetoothPermissions()) {
            val paired = p2p.getPairedBluetoothDevices()
            paired.forEach { dev ->
                root.addView(TextView(this).apply {
                    text = "📱 BT: ${dev.name ?: dev.address} — Tap to Send"
                    textSize = 12f
                    setTextColor(Color.parseColor(textMainHex))
                    setPadding(22, 16, 22, 16)
                    background = roundedBg(cardHex, 18f, strokeHex)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
                    setOnClickListener {
                        if (books.isEmpty()) return@setOnClickListener
                        val firstBook = books.first()
                        val content = storage.readBookContent(profile.id, firstBook.fileName)
                        val payload = p2p.buildBookPayload(profile.name, firstBook.fileName, firstBook.pillar, content, profile.xp, firstBook.safeLevel)
                        p2p.sendOverBluetooth(dev, payload) { _, msg ->
                            runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() }
                        }
                    }
                })
            }
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun ensureBluetoothPermissions(): Boolean {
        if (hasBluetoothPermissions()) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                BT_PERMISSION_CODE
            )
        }
        return false
    }

    // ================= PROFILES & BACKUP SCREEN =================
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
            val extra = listOfNotNull(
                p.userClass.takeIf { it.isNotBlank() },
                p.dob.takeIf { it.isNotBlank() },
                p.mobile.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            col.addView(TextView(this).apply {
                text = "Lvl ${p.level}/12 • ${p.xp} XP" + if (extra.isNotEmpty()) "\n$extra" else ""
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
            setOnClickListener { showCreateProfileDialog() }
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
    }

    // ================= ONLINE DECENTRALIZED LIBRARY =================
    private fun buildOnlineScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!
        val strokeHex = c["stroke"]!!
        val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!
        val accentHex = c["accent"]!!

        val profile = storage.getActiveProfile()
        val isAdmin = OnlineSyncManager.getAdminToken(this).isNotEmpty()

        root.addView(TextView(this).apply {
            text = onlineStatusText + if (isAdmin) "  [🛡 ADMIN]" else ""
            textSize = 12f
            setTextColor(Color.parseColor(if (isAdmin) accentHex else textSubHex))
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
                            onlineStatusText = "Loaded ${onlineBooks.size} books"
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
                    OnlineSyncManager.downloadBookText(entry.rawUrl) { ok, text, err ->
                        runOnUiThread {
                            if (ok) {
                                storage.addBookToProfile(profile.id, entry.fileName, text, entry.pillar, entry.contentHash, "approved", 1)
                                Toast.makeText(this@MainActivity, "Saved to ${profile.name} library!", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(this@MainActivity, "Error: $err", Toast.LENGTH_SHORT).show()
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
                if (ok) { onlineBooks = OnlineSyncManager.parseBooks(json); renderUI() }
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
                if (ok) { onlineBooks = OnlineSyncManager.parseBooks(json); renderUI() }
            }
        }
    }

    // ================= DIALOGS =================
    private fun showCreateProfileDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val nameInput = EditText(this).apply { hint = "Full Name" }
        val dobInput = EditText(this).apply { hint = "Date of Birth (DD/MM/YYYY)" }
        val classInput = EditText(this).apply { hint = "Class / Exam" }
        val mobileInput = EditText(this).apply { hint = "Mobile Number" }
        listOf(nameInput, dobInput, classInput, mobileInput).forEach { layout.addView(it) }

        AlertDialog.Builder(this@MainActivity)
            .setTitle("New Profile")
            .setView(layout)
            .setPositiveButton("Create") { _, _ ->
                val n = nameInput.text.toString().trim()
                if (n.isNotEmpty()) {
                    storage.createProfile(n, dobInput.text.toString(), classInput.text.toString(), mobileInput.text.toString())
                    renderUI()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAdminTokenDialog() {
        val saved = OnlineSyncManager.getAdminToken(this)
        val statusMsg = if (saved.isNotEmpty()) {
            "✅ Admin Mode: ACTIVE (Saved: ••••${saved.takeLast(4)})\nNaya token daalkar update kar sakte hain ya Clear dabayein."
        } else {
            "Yeh token sirf is phone mein locally save hoga. Code mein nahi jayega."
        }
        val input = EditText(this@MainActivity).apply { hint = "Paste GitHub Fine-Grained Token" }
        AlertDialog.Builder(this@MainActivity)
            .setTitle("Admin Setup (Only This Device)")
            .setMessage(statusMsg)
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
        val elapsedSec = ((System.currentTimeMillis() - readerStartTime) / 1000L)
        if (elapsedSec < 30L) {
            Toast.makeText(
                this@MainActivity,
                "Pehle kam se kam 30 second padhein (${30 - elapsedSec}s bache hain)!",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val ratings = arrayOf("⭐ 1 Star", "⭐⭐ 2 Stars", "⭐⭐⭐ 3 Stars", "⭐⭐⭐⭐ 4 Stars", "⭐⭐⭐⭐⭐ 5 Stars")
        AlertDialog.Builder(this@MainActivity)
            .setTitle("Rate this Book (+50 XP)")
            .setItems(ratings) { _, which ->
                val stars = which + 1
                val profile = storage.getActiveProfile()
                val wordCount = if (pdfRenderer != null) pdfPageCount * 200 else selectedBookContent.split("\\s+".toRegex()).size
                profile.lastWpm = ((wordCount * 60) / elapsedSec.toInt()).coerceIn(20, 450)
                profile.minutesToday += (elapsedSec / 60L).toInt().coerceAtLeast(1)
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
                closePdfRenderer()
                readerStartTime = 0L
                Toast.makeText(this@MainActivity, "Rated $stars★ • +50 XP earned!", Toast.LENGTH_SHORT).show()
                currentScreen = "HOME"
                renderUI()
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    private fun launchBookPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/pdf", "application/epub+zip"))
        }
        startActivityForResult(intent, PICK_BOOK_CODE)
    }

    private fun showCategoryAndLevelDialog(onSelected: (pillar: String, level: Int) -> Unit) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 24, 44, 10)
        }
        layout.addView(TextView(this).apply { text = "Category (8 Pillars):"; textSize = 13f; setTypeface(null, Typeface.BOLD) })
        val catSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, pillarList)
            if (pendingImportPillar.isNotEmpty()) {
                val idx = pillarList.indexOfFirst { it.equals(pendingImportPillar, ignoreCase = true) }
                if (idx >= 0) setSelection(idx)
            }
        }
        layout.addView(catSpinner)

        layout.addView(TextView(this).apply {
            text = "Book Level (1 to 12):"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 20, 0, 0)
        })
        val levels = (1..12).map { "Level $it" }
        val lvlSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, levels)
        }
        layout.addView(lvlSpinner)

        AlertDialog.Builder(this@MainActivity)
            .setTitle("Select Book Category & Level")
            .setView(layout)
            .setPositiveButton("Save Book") { _, _ ->
                onSelected(pillarList[catSpinner.selectedItemPosition], lvlSpinner.selectedItemPosition + 1)
            }
            .setNegativeButton("Cancel", null)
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

                showCategoryAndLevelDialog { chosenPillar, chosenLevel ->
                    try {
                        when {
                            lower.endsWith(".epub") -> {
                                val text = BookParser.extractEpubText(this, uri)
                                val hash = p2p.sha256(text)
                                storage.addBookToProfile(profile.id, fileName, text, chosenPillar, hash, "approved", chosenLevel)
                            }
                            lower.endsWith(".pdf") -> {
                                val destDir = storage.getProfileBooksDir(profile.id)
                                val saved = BookParser.copyPdfToProfile(this, uri, destDir, fileName)
                                if (saved != null) {
                                    storage.addBookToProfile(profile.id, fileName, "PDF_FILE:${saved.absolutePath}", chosenPillar, p2p.sha256(fileName), "approved", chosenLevel)
                                }
                            }
                            else -> {
                                val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                                if (content.isNotBlank()) {
                                    val hash = p2p.sha256(content)
                                    storage.addBookToProfile(profile.id, fileName, content, chosenPillar, hash, "approved", chosenLevel)
                                }
                            }
                        }
                        Toast.makeText(this, "Saved in $chosenPillar (Lvl $chosenLevel)!", Toast.LENGTH_SHORT).show()
                        renderUI()
                    } catch (e: Exception) {
                        Toast.makeText(this, "Import error: ${e.message}", Toast.LENGTH_SHORT).show()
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
