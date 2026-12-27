package com.rodiyabuddy.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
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
    private val PICK_DICT_CODE = 203
    private val PICK_ONLINE_BOOK_CODE = 204
    private val BT_PERMISSION_CODE = 301

    private var pendingOnlinePublishIsAdmin = false

    private lateinit var storage: StorageManager
    private lateinit var dictionary: OfflineDictionary
    private lateinit var p2p: P2PSyncManager
    private lateinit var torrentNode: TorrentNodeManager

    private val themeNames = listOf("Cream", "Sepia", "Mint", "Dark")
    private val bookThemeNames = listOf("White", "Sepia", "Mint", "Night")
    private var bookThemeIdx = 0

    private var currentScreen = "SPLASH"
    private var isFullScreenReading = false
    private var adminTab = "PENDING"

    private var selectedLocalSubject = ""
    private var selectedLocalLevel = 1
    private var selectedPillarName = ""
    private var selectedOnlineLevel = 1
    private var selectedBookFileName = ""
    private var selectedBookTitle = ""
    private var selectedBookContent = ""
    private var isOnlineTempReading = false
    private var readerStartTime = 0L

    private var pdfRenderer: PdfRenderer? = null
    private var pdfFd: ParcelFileDescriptor? = null
    private var pdfPageIndex = 0
    private var pdfPageCount = 0

    private var isAutoScrolling = false
    private var autoScrollSpeed = 3
    private val scrollHandler = Handler(Looper.getMainLooper())
    private var activeScrollView: ScrollView? = null
    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (isAutoScrolling && currentScreen == "READER") {
                activeScrollView?.smoothScrollBy(0, autoScrollSpeed)
                scrollHandler.postDelayed(this, 35)
            }
        }
    }

    // 3 ALAG STATES: Online DHT Node, Local Wi-Fi, Bluetooth
    private var isNodeOnline = false
    private var nodeStatusText = "Online Node: OFF"

    private var isLocalWifiOn = false
    private var localWifiStatusText = "Local Wi-Fi: OFF"
    private val discoveredPeers = mutableMapOf<String, NearbyPeer>()

    private var isBluetoothOn = false
    private var btStatusText = "Bluetooth: OFF"

    // Online Decentralized Sync & Admin
    private var onlineStatusText = "Tap 'Refresh' to sync online books"
    private var onlineIndexJson: JSONObject? = null
    private var onlineIndexSha = ""
    private var onlineBooks: List<OnlineBookEntry> = emptyList()

    private val localSubjects = listOf(
        "Maths", "Science", "Social Science (SS)", "Art & Culture",
        "Computer", "Reasoning & Competition", "English / Hindi", "Other / General"
    )
    private val localSubjectIcons = listOf("📐", "🔬", "🌍", "🎨", "💻", "🧠", "📖", "📚")

    private val pillarList = listOf(
        "Languages & Literature", "Mathematics & Logic", "Natural Sciences",
        "Social Sciences & Humanities", "Technology & Engineering",
        "Arts, Design & Creativity", "Health & Wellness", "General Knowledge & GK"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = StorageManager(this)
        dictionary = OfflineDictionary(this)
        p2p = P2PSyncManager(this)
        torrentNode = TorrentNodeManager(this)
        bookThemeIdx = getSharedPreferences("RodiyaBuddyPrefs", MODE_PRIVATE).getInt("book_theme_idx", 0)
        renderUI()
        startNetworkNodeMonitor()

        scrollHandler.postDelayed({
            if (currentScreen == "SPLASH") {
                currentScreen = if (storage.hasCompletedInitialSetup()) "HOME" else "SETUP"
                renderUI()
            }
        }, 3000)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAutoScroll()
        closePdfRenderer()
        if (isNodeOnline) stopOnlineNode()
        p2p.stopAll()
    }

    // ================= 1. REAL ONLINE DHT NODE (WIFI AUTO / MOBILE ASK) =================
    private fun startNetworkNodeMonitor() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = cm.getNetworkCapabilities(network) ?: return
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                val isMobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

                runOnUiThread {
                    if (isWifi && !isNodeOnline) {
                        startOnlineNode("Starting DHT Node (Wi-Fi)...")
                    } else if (isMobile && !isNodeOnline) {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Join Online DHT Node?")
                            .setMessage("Aap Mobile Data par hain. Kya aap Real BitTorrent/DHT Node ON karke books seed karna aur Node Points (NP) kamana chahte hain?")
                            .setPositiveButton("Haan, ON") { _, _ ->
                                startOnlineNode("Starting DHT Node (Mobile Data)...")
                            }
                            .setNegativeButton("Nahi", null)
                            .show()
                    }
                }
            }

            override fun onLost(network: Network) {
                runOnUiThread {
                    if (isNodeOnline) stopOnlineNode()
                }
            }
        })
    }

    private fun startOnlineNode(initialMsg: String) {
        val p = storage.getActiveProfile()
        isNodeOnline = true
        p.isNodeActive = true
        p.nodeLastStartTime = System.currentTimeMillis()
        storage.updateActiveProfile(p)
        nodeStatusText = initialMsg
        renderUI()

        torrentNode.startNode(
            onDownloadFinished = { fileName, infoHash, savePath ->
                val file = File(savePath, fileName)
                if (!file.exists()) return@startNode
                val isTempCache = savePath.contains("online_read")
                val content = if (fileName.lowercase().endsWith(".pdf")) {
                    "PDF_FILE:${file.absolutePath}"
                } else {
                    try { file.readText() } catch (_: Exception) { "" }
                }
                if (content.isBlank()) return@startNode

                if (isTempCache) {
                    runOnUiThread {
                        openTempBookInReader(fileName.removeSuffix(".txt"), content)
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Download complete! Ab Subject & Level chunein", Toast.LENGTH_SHORT).show()
                        showSubjectAndLevelDialog { chosenSubject, chosenLevel ->
                            storage.addBookToProfile(
                                p.id,
                                fileName.removeSuffix(".txt"),
                                content,
                                chosenSubject,
                                infoHash,
                                "approved",
                                chosenLevel
                            )
                            Toast.makeText(this@MainActivity, "Saved to $chosenSubject • L$chosenLevel", Toast.LENGTH_SHORT).show()
                            renderUI()
                        }
                    }
                }
            }
        ) { status ->
            runOnUiThread {
                nodeStatusText = status
                renderUI()
            }
        }
    }

    private fun stopOnlineNode() {
        val p = storage.getActiveProfile()
        if (p.nodeLastStartTime > 0L) {
            val mins = ((System.currentTimeMillis() - p.nodeLastStartTime) / 60000L).toInt()
            if (mins > 0) {
                p.nodeMinutesToday += mins
                p.nodePoints += (mins / 6)
            }
        }
        p.isNodeActive = false
        p.nodeLastStartTime = 0L
        storage.updateActiveProfile(p)
        isNodeOnline = false
        torrentNode.stopNode { status ->
            runOnUiThread {
                nodeStatusText = status
                renderUI()
            }
        }
    }

    private fun closePdfRenderer() {
        try { pdfRenderer?.close() } catch (_: Exception) {}
        try { pdfFd?.close() } catch (_: Exception) {}
        pdfRenderer = null; pdfFd = null; pdfPageIndex = 0; pdfPageCount = 0
    }

    private fun stopAutoScroll() {
        isAutoScrolling = false
        scrollHandler.removeCallbacks(autoScrollRunnable)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (isFullScreenReading) { isFullScreenReading = false; renderUI(); return }
        stopAutoScroll()
        when (currentScreen) {
            "READER" -> {
                closePdfRenderer(); recordReadingTimeOnly()
                if (isOnlineTempReading) {
                    isOnlineTempReading = false
                    currentScreen = "ONLINE_BOOKS"
                } else {
                    currentScreen = if (selectedLocalSubject.isNotEmpty()) "LOCAL_BOOKS" else "HOME"
                }
                renderUI()
            }
            "LOCAL_BOOKS" -> { currentScreen = "LOCAL_LEVELS"; renderUI() }
            "LOCAL_LEVELS" -> { selectedLocalSubject = ""; currentScreen = "HOME"; renderUI() }
            "ONLINE_BOOKS" -> { currentScreen = "ONLINE_LEVELS"; renderUI() }
            "ONLINE_LEVELS", "ADMIN" -> { currentScreen = "ONLINE"; renderUI() }
            "ONLINE", "SYNC", "PROFILES" -> { currentScreen = "HOME"; renderUI() }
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
            "Cream" -> mapOf("bg" to "#FBF0D9", "card" to "#FFFDF8", "stroke" to "#E5D8BE", "textMain" to "#2C241B", "textSub" to "#70604E", "accent" to "#4F46E5", "pillBg" to "#EDE9FE", "lightBar" to "true")
            "Sepia" -> mapOf("bg" to "#F4ECD8", "card" to "#FCF7EC", "stroke" to "#DECFAF", "textMain" to "#2B2219", "textSub" to "#6E5D4A", "accent" to "#7C4D25", "pillBg" to "#EADFC6", "lightBar" to "true")
            "Mint" -> mapOf("bg" to "#E8F3E8", "card" to "#F5FAF5", "stroke" to "#C9DFCA", "textMain" to "#1E2D20", "textSub" to "#4F6652", "accent" to "#2F7D4C", "pillBg" to "#DCEADB", "lightBar" to "true")
            else -> mapOf("bg" to "#121212", "card" to "#1E1E1E", "stroke" to "#2E2E2E", "textMain" to "#ECECEC", "textSub" to "#9E9E9E", "accent" to "#818CF8", "pillBg" to "#282838", "lightBar" to "false")
        }
    }

    private fun getBookColors(): Map<String, String> {
        return when (bookThemeNames[bookThemeIdx]) {
            "Sepia" -> mapOf("bg" to "#F4ECD8", "text" to "#2B2219")
            "Mint" -> mapOf("bg" to "#E6F4EA", "text" to "#1B3121")
            "Night" -> mapOf("bg" to "#121212", "text" to "#E5E5E5")
            else -> mapOf("bg" to "#FFFFFF", "text" to "#1A1A1A")
        }
    }

    private fun renderUI() {
        val c = getColors()
        val bgHex = c["bg"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!
        val accentHex = c["accent"]!!; val pillBgHex = c["pillBg"]!!; val isLightBar = c["lightBar"] == "true"

        window.statusBarColor = Color.parseColor(bgHex)
        window.navigationBarColor = Color.parseColor(bgHex)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.decorView.systemUiVisibility = if (isFullScreenReading) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else if (isLightBar) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(if (currentScreen == "READER") getBookColors()["bg"]!! else bgHex))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        if (currentScreen == "SPLASH") { buildSplashScreen(outer, c); setContentView(outer); return }

        if (!isFullScreenReading) {
            val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(28, 24, 28, 16); setBackgroundColor(Color.parseColor(bgHex)) }
            if (currentScreen != "HOME" && currentScreen != "SETUP") {
                topBar.addView(TextView(this).apply { text = "←"; textSize = 22f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); setPadding(0, 0, 20, 0); setOnClickListener { onBackPressed() } })
            }
            topBar.addView(TextView(this).apply {
                text = when (currentScreen) {
                    "SETUP" -> "Create Profile"; "LOCAL_LEVELS" -> selectedLocalSubject; "LOCAL_BOOKS" -> "$selectedLocalSubject • L$selectedLocalLevel"
                    "ONLINE" -> "Online Library"; "ONLINE_LEVELS" -> selectedPillarName; "ONLINE_BOOKS" -> "Level $selectedOnlineLevel"
                    "ADMIN" -> "Admin Panel"; "READER" -> selectedBookTitle; "SYNC" -> "Node & Sharing"; "PROFILES" -> "Profiles"; else -> "RodiyaBuddy"
                }
                textSize = if (currentScreen == "HOME") 20f else 17f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (currentScreen == "HOME") {
                topBar.addView(TextView(this).apply {
                    text = "🌐 Online"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); setPadding(24, 12, 24, 12)
                    background = roundedBg(accentHex, 999f, accentHex)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = 10 }
                    setOnClickListener { currentScreen = "ONLINE"; renderUI() }
                })
            }
            val themeIdx = storage.getThemeIndex()
            val themeEmoji = when (themeNames[themeIdx]) { "Cream" -> "📜"; "Sepia" -> "☕"; "Mint" -> "🌿"; else -> "🌙" }
            topBar.addView(TextView(this).apply { text = themeEmoji; textSize = 14f; setPadding(20, 10, 20, 10); background = roundedBg(pillBgHex, 999f, strokeHex); setOnClickListener { storage.setThemeIndex((themeIdx + 1) % themeNames.size); renderUI() } })
            outer.addView(topBar)
            outer.addView(View(this).apply { setBackgroundColor(Color.parseColor(strokeHex)); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2) })
        }

        val scrollView = ScrollView(this).apply { isVerticalScrollBarEnabled = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        activeScrollView = scrollView
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(if (isFullScreenReading) 16 else 30, if (isFullScreenReading) 16 else 22, if (isFullScreenReading) 16 else 30, 60) }

        when (currentScreen) {
            "SETUP" -> buildSetupScreen(body, c)
            "HOME" -> buildOfflineHomeScreen(body, c)
            "LOCAL_LEVELS" -> buildLocalLevelsScreen(body, c)
            "LOCAL_BOOKS" -> buildLocalBooksScreen(body, c)
            "ONLINE" -> buildOnlinePillarsScreen(body, c)
            "ONLINE_LEVELS" -> buildOnlineLevelsScreen(body, c)
            "ONLINE_BOOKS" -> buildOnlineBooksListScreen(body, c)
            "ADMIN" -> buildAdminPage(body, c)
            "READER" -> buildReaderScreen(body, c)
            "SYNC" -> buildSyncScreen(body, c)
            "PROFILES" -> buildProfilesScreen(body, c)
        }
        scrollView.addView(body); outer.addView(scrollView); setContentView(outer)
    }

    // ================= SPLASH & SETUP =================
    private fun buildSplashScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val accentHex = c["accent"]!!
        val hasSetup = storage.hasCompletedInitialSetup(); val profile = storage.getActiveProfile()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(48, 48, 48, 48)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { currentScreen = if (hasSetup) "HOME" else "SETUP"; renderUI() }
        }
        val logoBox = LinearLayout(this).apply { gravity = Gravity.CENTER; background = roundedBg(cardHex, 60f, accentHex); layoutParams = LinearLayout.LayoutParams(320, 320).apply { bottomMargin = 42 } }
        logoBox.addView(ImageView(this).apply { setImageResource(R.drawable.ic_launcher); layoutParams = LinearLayout.LayoutParams(250, 250); scaleType = ImageView.ScaleType.FIT_CENTER })
        container.addView(logoBox)
        container.addView(TextView(this).apply { text = "RodiyaBuddy"; textSize = 34f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); gravity = Gravity.CENTER; setPadding(0, 0, 0, 14) })
        container.addView(TextView(this).apply { text = if (hasSetup) "Welcome, ${profile.name}" else "Welcome! Setup your profile"; textSize = 21f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(accentHex)); gravity = Gravity.CENTER; setPadding(0, 0, 0, 24) })
        if (hasSetup) { container.addView(TextView(this).apply { text = "Level ${profile.level}/12  •  🔥 ${profile.streakDays}d streak"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); setPadding(36, 16, 36, 16); background = roundedBg(cardHex, 999f, strokeHex) }) }
        root.addView(container)
    }

    private fun buildSetupScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        root.addView(TextView(this).apply { text = "Apna offline profile banayein."; textSize = 13f; setTextColor(Color.parseColor(textSubHex)); setPadding(0, 0, 0, 20) })
        val nameInput = EditText(this).apply { hint = "Full Name (e.g. Ramveer)" }
        val dobInput = EditText(this).apply { hint = "Date of Birth (DD/MM/YYYY)" }
        val classInput = EditText(this).apply { hint = "Class / Exam (e.g. 12th / B.Sc)" }
        val mobileInput = EditText(this).apply { hint = "Mobile Number (optional)" }
        listOf(nameInput, dobInput, classInput, mobileInput).forEach { field ->
            field.setPadding(28, 22, 28, 22); field.background = roundedBg(cardHex, 24f, strokeHex)
            field.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 }
            root.addView(field)
        }
        root.addView(pillButton("Save Profile & Start", accentHex, "#FFFFFF", accentHex) {
            val n = nameInput.text.toString().trim()
            if (n.isEmpty()) { Toast.makeText(this@MainActivity, "Kripya naam likhein", Toast.LENGTH_SHORT).show(); return@pillButton }
            storage.createProfile(n, dobInput.text.toString().trim(), classInput.text.toString().trim(), mobileInput.text.toString().trim(), true)
            currentScreen = "HOME"; renderUI()
        })
    }

    // ================= OFFLINE HOME =================
    private fun buildOfflineHomeScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!
        val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!; val pillBgHex = c["pillBg"]!!
        val profile = storage.getActiveProfile(); val books = storage.getBooksForProfile(profile.id)

        val profileCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(30, 26, 30, 26); background = roundedBg(cardHex, 32f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 18 }
            setOnClickListener { currentScreen = "PROFILES"; renderUI() }
        }
        val pTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        pTop.addView(TextView(this).apply { text = profile.name.firstOrNull()?.uppercase() ?: "R"; textSize = 20f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = roundedBg(accentHex, 999f, accentHex); layoutParams = LinearLayout.LayoutParams(92, 92).apply { rightMargin = 20 } })
        val nameCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        nameCol.addView(TextView(this).apply { text = profile.name + if (profile.hasDiamondBadge) " 💎" else ""; textSize = 18f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
        nameCol.addView(TextView(this).apply { text = "Lvl ${profile.level}/12 • ${profile.xp} XP" + if (profile.nodePoints > 0 || isNodeOnline) " • 💎 ${profile.nodePoints} NP" else ""; textSize = 12f; setTextColor(Color.parseColor(accentHex)) })
        pTop.addView(nameCol)
        pTop.addView(TextView(this).apply { text = "🔥 ${profile.streakDays}d"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(accentHex)); setPadding(20, 10, 20, 10); background = roundedBg(pillBgHex, 999f, strokeHex) })
        profileCard.addView(pTop)
        profileCard.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 500; progress = profile.xpInLevel.coerceAtLeast(15); progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(accentHex)); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(pillBgHex)); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 14).apply { topMargin = 18; bottomMargin = 18 } })
        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 3f }
        statsRow.addView(createStatPill("Speed", "${profile.lastWpm} WPM", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Offline", "${books.size}", pillBgHex, strokeHex, textMainHex, textSubHex))
        statsRow.addView(createStatPill("Today", "${profile.minutesToday}m", pillBgHex, strokeHex, textMainHex, textSubHex))
        profileCard.addView(statsRow); root.addView(profileCard)

        val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 22 } }
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipRow.addView(orionChip("＋ Import Book", true, accentHex, pillBgHex, textMainHex) { launchBookPicker() })
        chipRow.addView(orionChip("📡 Node & Share", isNodeOnline || isLocalWifiOn || isBluetoothOn, accentHex, pillBgHex, textMainHex) { currentScreen = "SYNC"; renderUI() })
        chipRow.addView(orionChip("🌐 Online Library", false, accentHex, pillBgHex, textMainHex) { currentScreen = "ONLINE"; renderUI() })
        chipScroll.addView(chipRow); root.addView(chipScroll)

        root.addView(TextView(this).apply { text = "My Local Subjects (Offline)"; textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); setPadding(4, 0, 0, 14) })
        var i = 0
        while (i < localSubjects.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 2f; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 } }
            for (j in 0..1) {
                if (i + j < localSubjects.size) {
                    val subject = localSubjects[i + j]; val icon = localSubjectIcons[i + j]; val count = books.count { it.pillar.equals(subject, ignoreCase = true) }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(28, 24, 28, 24); background = roundedBg(cardHex, 28f, strokeHex)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (j == 0) rightMargin = 8 else leftMargin = 8 }
                        setOnClickListener { selectedLocalSubject = subject; currentScreen = "LOCAL_LEVELS"; renderUI() }
                    }
                    card.addView(TextView(this).apply { text = icon; textSize = 26f; setPadding(0, 0, 0, 8) })
                    card.addView(TextView(this).apply { text = subject; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); maxLines = 2; minLines = 2 })
                    card.addView(TextView(this).apply { text = "12 Levels • $count books"; textSize = 11f; setTextColor(Color.parseColor(accentHex)) })
                    row.addView(card)
                }
            }
            root.addView(row); i += 2
        }
    }

    private fun buildLocalLevelsScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        val subjectBooks = storage.getBooksForProfile(storage.getActiveProfile().id).filter { it.pillar.equals(selectedLocalSubject, ignoreCase = true) }
        var lvl = 1
        while (lvl <= 12) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 3f; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 } }
            for (j in 0..2) {
                if (lvl <= 12) {
                    val cur = lvl; val cnt = subjectBooks.count { it.safeLevel == cur }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(16, 26, 16, 26); background = roundedBg(cardHex, 24f, if (cnt > 0) accentHex else strokeHex)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(6, 0, 6, 0) }
                        setOnClickListener { selectedLocalLevel = cur; currentScreen = "LOCAL_BOOKS"; renderUI() }
                    }
                    card.addView(TextView(this).apply { text = "Level $cur"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
                    card.addView(TextView(this).apply { text = "$cnt books"; textSize = 10f; setTextColor(Color.parseColor(if (cnt > 0) accentHex else textSubHex)) })
                    row.addView(card)
                }; lvl++
            }; root.addView(row)
        }
    }

    private fun buildLocalBooksScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        val profile = storage.getActiveProfile()
        val books = storage.getBooksForProfile(profile.id).filter { it.pillar.equals(selectedLocalSubject, ignoreCase = true) && it.safeLevel == selectedLocalLevel }
        if (books.isEmpty()) { root.addView(TextView(this).apply { text = "Is level mein abhi koi book nahi hai. Home screen ke '＋ Import Book' se add karein."; textSize = 13f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER; setPadding(24, 40, 24, 40); background = roundedBg(cardHex, 26f, strokeHex) }); return }
        books.forEach { root.addView(buildBookRowCard(profile.id, it, cardHex, strokeHex, textMainHex, accentHex)) }
    }

    // ================= CLEAN NODE & SHARING SCREEN (SIRF ON/OFF TOGGLES) =================
    @SuppressLint("MissingPermission")
    private fun buildSyncScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        val profile = storage.getActiveProfile()

        val onReceive: (JSONObject) -> Unit = { json ->
            val hash = json.optString("contentHash", ""); val fileName = json.optString("fileName", "shared_${System.currentTimeMillis()}.txt")
            val pillar = json.optString("pillar", localSubjects.last()); val content = json.optString("content", ""); val bLevel = json.optInt("bookLevel", 1)
            if (!storage.getBlockedHashes().contains(hash) && content.isNotBlank()) {
                storage.addBookToProfile(profile.id, fileName, content, pillar, hash, "local", bLevel)
                runOnUiThread { Toast.makeText(this@MainActivity, "Received: $fileName", Toast.LENGTH_SHORT).show(); renderUI() }
            }
        }

        val nodeCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(26, 22, 26, 22); background = roundedBg(cardHex, 28f, if (isNodeOnline) accentHex else strokeHex); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 18 } }
        nodeCard.addView(TextView(this).apply { text = "1. 🌐 Online DHT Node (Real Seeding)"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
        nodeCard.addView(TextView(this).apply { text = "$nodeStatusText\nNode Points: ${profile.nodePoints} NP • Today: ${profile.nodeMinutesToday}/60m" + if (profile.hasDiamondBadge) " 💎" else ""; textSize = 12f; setTextColor(Color.parseColor(textSubHex)); setPadding(0, 6, 0, 14) })
        nodeCard.addView(pillButton(if (isNodeOnline) "Turn OFF DHT Node" else "Turn ON DHT Node (Earn NP)", if (isNodeOnline) "#7A2E2E" else accentHex, "#FFFFFF", strokeHex) {
            if (isNodeOnline) stopOnlineNode() else startOnlineNode("Starting DHT Node...")
        })
        root.addView(nodeCard)

        val wifiCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(26, 22, 26, 22); background = roundedBg(cardHex, 28f, if (isLocalWifiOn) accentHex else strokeHex); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 18 } }
        wifiCard.addView(TextView(this).apply { text = "2. 📡 Local Wi-Fi / Hotspot (No NP)"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
        wifiCard.addView(TextView(this).apply { text = "$localWifiStatusText\nBook bhejne ke liye Local Books list mein 'Share' dabayein."; textSize = 12f; setTextColor(Color.parseColor(textSubHex)); setPadding(0, 6, 0, 14) })
        wifiCard.addView(pillButton(if (isLocalWifiOn) "Turn OFF Local Wi-Fi" else "Turn ON Local Wi-Fi", if (isLocalWifiOn) "#7A2E2E" else accentHex, "#FFFFFF", strokeHex) {
            if (isLocalWifiOn) { isLocalWifiOn = false; discoveredPeers.clear(); p2p.stopAll(); localWifiStatusText = "Local Wi-Fi: OFF" }
            else { isLocalWifiOn = true; p2p.goOnlineWifi(profile, onReceive, { peer -> runOnUiThread { discoveredPeers[peer.id] = peer; localWifiStatusText = "Local Wi-Fi: ON • ${discoveredPeers.size} nearby"; renderUI() } }) { msg -> runOnUiThread { localWifiStatusText = msg; renderUI() } } }
            renderUI()
        })
        wifiCard.addView(pillButton(if (profile.isVisibleLocally) "👁 My Profile: SHOWN (Tap to Hide)" else "🙈 My Profile: HIDDEN (Tap to Show)", cardHex, textMainHex, if (profile.isVisibleLocally) accentHex else strokeHex) {
            profile.isVisibleLocally = !profile.isVisibleLocally; storage.updateActiveProfile(profile)
            if (isLocalWifiOn) { p2p.stopAll(); isLocalWifiOn = false; discoveredPeers.clear(); localWifiStatusText = "Visibility changed — turn Local Wi-Fi ON again" }
            renderUI()
        })
        root.addView(wifiCard)

        val btCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(26, 22, 26, 22); background = roundedBg(cardHex, 28f, if (isBluetoothOn) accentHex else strokeHex) }
        btCard.addView(TextView(this).apply { text = "3. 🔵 Bluetooth Receiver (No NP)"; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
        btCard.addView(TextView(this).apply { text = "$btStatusText\nBook bhejne ke liye Local Books list mein 'Share' dabayein."; textSize = 12f; setTextColor(Color.parseColor(textSubHex)); setPadding(0, 6, 0, 14) })
        btCard.addView(pillButton(if (isBluetoothOn) "Turn OFF Bluetooth Receiver" else "Turn ON Bluetooth Receiver", if (isBluetoothOn) "#7A2E2E" else accentHex, "#FFFFFF", strokeHex) {
            if (isBluetoothOn) { isBluetoothOn = false; p2p.stopAll(); btStatusText = "Bluetooth: OFF"; renderUI() }
            else if (ensureBluetoothPermissions()) { isBluetoothOn = true; p2p.startBluetoothReceiver(onReceive) { msg -> runOnUiThread { btStatusText = msg; renderUI() } }; renderUI() }
        })
        root.addView(btCard)
    }

    // ================= SHARE DIALOG FROM BOOK LIST =================
    @SuppressLint("MissingPermission")
    private fun showShareBookDialog(book: BookMeta) {
        val profile = storage.getActiveProfile()
        val payload = p2p.buildBookPayload(profile.name, book.fileName, book.pillar, storage.readBookContent(profile.id, book.fileName), profile.xp, book.safeLevel)
        val options = arrayOf("📡 Share via Local Wi-Fi", "🔵 Share via Bluetooth")

        AlertDialog.Builder(this)
            .setTitle("Share '${book.title}'")
            .setItems(options) { _, which ->
                if (which == 0) {
                    if (!isLocalWifiOn) {
                        Toast.makeText(this, "Pehle Node & Sharing mein Local Wi-Fi ON karein!", Toast.LENGTH_SHORT).show()
                        return@setItems
                    }
                    val peers = discoveredPeers.values.toList()
                    if (peers.isEmpty()) {
                        Toast.makeText(this, "Koi nearby profile nahi mila — samne wale ka Local Wi-Fi ON aur Show karein", Toast.LENGTH_LONG).show()
                        return@setItems
                    }
                    val names = peers.map { "👤 ${it.displayName} (Lvl ${it.level})" }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("Select Receiver (Wi-Fi)").setItems(names) { _, pIdx ->
                        p2p.sendToPeer(peers[pIdx], payload) { _, msg -> runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() } }
                    }.setNegativeButton("Cancel", null).show()
                } else {
                    if (!ensureBluetoothPermissions()) return@setItems
                    val devices = p2p.getPairedBluetoothDevices()
                    if (devices.isEmpty()) {
                        Toast.makeText(this, "Bluetooth ON karein aur receiver device pair karein", Toast.LENGTH_SHORT).show()
                        return@setItems
                    }
                    val names = devices.map { "📱 ${it.name ?: it.address}" }.toTypedArray()
                    AlertDialog.Builder(this).setTitle("Select Receiver (Bluetooth)").setItems(names) { _, dIdx ->
                        p2p.sendOverBluetooth(devices[dIdx], payload) { _, msg -> runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show() } }
                    }.setNegativeButton("Cancel", null).show()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    private fun ensureBluetoothPermissions(): Boolean {
        if (hasBluetoothPermissions()) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), BT_PERMISSION_CODE)
        return false
    }

    // ================= ONLINE LIBRARY + READ ONLINE + RATING & REPORT =================
    private fun getBookStatsText(bookId: String): String {
        val arr = onlineIndexJson?.optJSONArray("books") ?: return ""
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("id") == bookId) {
                val author = obj.optString("authorKey", "Unknown")
                val rSum = obj.optInt("ratingSum", 0)
                val rCnt = obj.optInt("ratingCount", 0)
                val avg = if (rCnt > 0) String.format("%.1f", rSum.toFloat() / rCnt) else "New"
                val reports = obj.optInt("reportCount", 0)
                val repStr = if (reports > 0) " • 🚩 $reports" else ""
                return "By: $author • ⭐ $avg ($rCnt)$repStr"
            }
        }
        return ""
    }

    private fun buildOnlinePillarsScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!; val pillBgHex = c["pillBg"]!!
        val isAdmin = OnlineSyncManager.getAdminToken(this).isNotEmpty(); val profile = storage.getActiveProfile()
        val canUserPublish = profile.xp >= 1000 && profile.level >= 7 && profile.minutesToday >= 120

        val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 } }
        val topActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topActions.addView(orionChip("🔄 Refresh", true, accentHex, pillBgHex, textMainHex) {
            onlineStatusText = "Syncing index.json..."; renderUI()
            OnlineSyncManager.fetchIndex { ok, json, sha, err ->
                runOnUiThread {
                    if (ok && json != null) { onlineIndexJson = json; onlineIndexSha = sha; onlineBooks = OnlineSyncManager.parseBooks(json); onlineStatusText = "Online: ${onlineBooks.size} books loaded" }
                    else onlineStatusText = "Error: $err"
                    renderUI()
                }
            }
        })
        topActions.addView(orionChip("＋ Publish (Magnet)", isAdmin || canUserPublish, accentHex, pillBgHex, textMainHex) {
            if (isAdmin || canUserPublish) showPublishOnlineDialog(isAdmin)
            else AlertDialog.Builder(this@MainActivity).setTitle("Publish Locked 🔒").setMessage("Zaroori:\n• XP: ${profile.xp}/1000\n• Level: ${profile.level}/7\n• Today Reading: ${profile.minutesToday}/120m").setPositiveButton("OK", null).show()
        })
        topActions.addView(orionChip(if (isAdmin) "🛡 Admin Page" else "🔐 Admin Login", false, accentHex, pillBgHex, textMainHex) {
            if (isAdmin) { currentScreen = "ADMIN"; renderUI() } else showAdminTokenDialog()
        })
        chipScroll.addView(topActions); root.addView(chipScroll)
        root.addView(TextView(this).apply { text = onlineStatusText; textSize = 12f; setTextColor(Color.parseColor(textSubHex)); setPadding(8, 0, 8, 16) })

        val icons = listOf("📚", "📐", "🔬", "🌍", "💻", "🎨", "💪", "🧠")
        var i = 0
        while (i < pillarList.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 2f; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 16 } }
            for (j in 0..1) {
                if (i + j < pillarList.size) {
                    val name = pillarList[i + j]; val approved = onlineBooks.count { it.status == "approved" && it.pillar.equals(name, ignoreCase = true) }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(28, 24, 28, 24); background = roundedBg(cardHex, 28f, strokeHex)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (j == 0) rightMargin = 8 else leftMargin = 8 }
                        setOnClickListener { selectedPillarName = name; currentScreen = "ONLINE_LEVELS"; renderUI() }
                    }
                    card.addView(TextView(this).apply { text = icons.getOrElse(i + j) { "📖" }; textSize = 26f; setPadding(0, 0, 0, 8) })
                    card.addView(TextView(this).apply { text = name; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); maxLines = 2; minLines = 2 })
                    card.addView(TextView(this).apply { text = "12 Levels • $approved books"; textSize = 11f; setTextColor(Color.parseColor(accentHex)) })
                    row.addView(card)
                }
            }; root.addView(row); i += 2
        }
    }

    private fun buildOnlineLevelsScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val accentHex = c["accent"]!!
        val userLevel = storage.getActiveProfile().level; var lvl = 1
        while (lvl <= 12) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 3f; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 } }
            for (j in 0..2) {
                if (lvl <= 12) {
                    val cur = lvl; val unlocked = cur <= userLevel || cur == 1
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(16, 26, 16, 26); background = roundedBg(cardHex, 24f, if (unlocked) accentHex else strokeHex)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(6, 0, 6, 0) }
                        setOnClickListener { selectedOnlineLevel = cur; currentScreen = "ONLINE_BOOKS"; renderUI() }
                    }
                    card.addView(TextView(this).apply { text = if (unlocked) "Level $cur" else "🔒 L$cur"; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(if (unlocked) textMainHex else "#888888")) })
                    row.addView(card)
                }; lvl++
            }; root.addView(row)
        }
    }

    private fun buildOnlineBooksListScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        val profile = storage.getActiveProfile()
        val matching = onlineBooks.filter { it.status == "approved" && it.pillar.equals(selectedPillarName, ignoreCase = true) }
        if (matching.isEmpty()) { root.addView(TextView(this).apply { text = "Is category mein abhi koi verified book nahi hai."; textSize = 13f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER; setPadding(24, 40, 24, 40); background = roundedBg(cardHex, 26f, strokeHex) }); return }
        matching.forEach { entry ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(26, 22, 26, 22); background = roundedBg(cardHex, 26f, strokeHex); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 } }
            card.addView(TextView(this).apply { text = entry.title; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
            card.addView(TextView(this).apply { text = getBookStatsText(entry.id).ifBlank { "${entry.pillar} • Verified" }; textSize = 11f; setTextColor(Color.parseColor(accentHex)); setPadding(0, 4, 0, 12) })

            if (entry.rawUrl.startsWith("magnet:")) {
                card.addView(pillButton("📖 Read Online (Temp Cache)", accentHex, "#FFFFFF", accentHex) {
                    val tempDir = File(cacheDir, "online_read").apply { if (!exists()) mkdirs() }
                    torrentNode.downloadFromMagnet(entry.rawUrl, tempDir) { msg ->
                        runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show() }
                    }
                })
                card.addView(pillButton("🧲 Download via DHT Nodes", cardHex, accentHex, accentHex) {
                    torrentNode.downloadFromMagnet(entry.rawUrl, storage.getProfileBooksDir(profile.id)) { msg ->
                        runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show() }
                    }
                })
            } else if (entry.rawUrl.isNotBlank()) {
                card.addView(pillButton("📖 Read Online", accentHex, "#FFFFFF", accentHex) {
                    Toast.makeText(this, "Loading online book...", Toast.LENGTH_SHORT).show()
                    OnlineSyncManager.downloadBookText(entry.rawUrl) { ok, text, err ->
                        runOnUiThread {
                            if (ok) openTempBookInReader(entry.title, text)
                            else Toast.makeText(this@MainActivity, "Error: $err", Toast.LENGTH_SHORT).show()
                        }
                    }
                })
                card.addView(pillButton("⬇ Download Offline", cardHex, accentHex, accentHex) {
                    OnlineSyncManager.downloadBookText(entry.rawUrl) { ok, text, err ->
                        runOnUiThread {
                            if (ok) {
                                showSubjectAndLevelDialog { chosenSubject, chosenLevel ->
                                    storage.addBookToProfile(profile.id, entry.fileName, text, chosenSubject, entry.contentHash, "approved", chosenLevel)
                                    Toast.makeText(this@MainActivity, "Saved to $chosenSubject • L$chosenLevel", Toast.LENGTH_SHORT).show()
                                    renderUI()
                                }
                            } else {
                                Toast.makeText(this@MainActivity, "Error: $err", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                })
            }

            val actRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 4 } }
            actRow.addView(smallBtn("⭐ Rate", cardHex, accentHex, accentHex) { showOnlineRateDialog(entry.id, entry.title) })
            actRow.addView(smallBtn("🚩 Report", cardHex, "#B00020", "#B00020") { reportOnlineBook(entry.id, entry.title) })
            card.addView(actRow)
            root.addView(card)
        }
    }

    private fun openTempBookInReader(title: String, content: String) {
        closePdfRenderer()
        isFullScreenReading = false
        isOnlineTempReading = true
        selectedBookFileName = ""
        selectedBookTitle = title
        selectedBookContent = content
        if (selectedBookContent.startsWith("PDF_FILE:")) {
            val f = File(selectedBookContent.removePrefix("PDF_FILE:").trim())
            if (f.exists()) { try { pdfFd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); pdfRenderer = PdfRenderer(pdfFd!!); pdfPageCount = pdfRenderer!!.pageCount; pdfPageIndex = 0 } catch (_: Exception) {} }
        }
        currentScreen = "READER"
        readerStartTime = System.currentTimeMillis()
        renderUI()
    }

    private fun showOnlineRateDialog(bookId: String, title: String) {
        val ratings = arrayOf("⭐ 1 Star", "⭐⭐ 2 Stars", "⭐⭐⭐ 3 Stars", "⭐⭐⭐⭐ 4 Stars", "⭐⭐⭐⭐⭐ 5 Stars")
        AlertDialog.Builder(this).setTitle("Rate: $title").setItems(ratings) { _, which ->
            val stars = which + 1
            val json = onlineIndexJson ?: return@setItems
            val arr = json.optJSONArray("books") ?: return@setItems
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (obj.optString("id") == bookId) {
                    obj.put("ratingSum", obj.optInt("ratingSum", 0) + stars)
                    obj.put("ratingCount", obj.optInt("ratingCount", 0) + 1)
                    break
                }
            }
            if (OnlineSyncManager.getAdminToken(this).isNotEmpty()) {
                OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, "Rate $title") { ok, msg ->
                    runOnUiThread { Toast.makeText(this@MainActivity, if (ok) "Rated $stars★!" else msg, Toast.LENGTH_SHORT).show(); renderUI() }
                }
            } else { Toast.makeText(this, "Rating saved locally ($stars★) — Admin sync par update hoga", Toast.LENGTH_SHORT).show(); renderUI() }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun reportOnlineBook(bookId: String, title: String) {
        val json = onlineIndexJson ?: return
        val arr = json.optJSONArray("books") ?: return
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("id") == bookId) {
                obj.put("reportCount", obj.optInt("reportCount", 0) + 1)
                break
            }
        }
        if (OnlineSyncManager.getAdminToken(this).isNotEmpty()) {
            OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, "Report $title") { ok, msg ->
                runOnUiThread { Toast.makeText(this@MainActivity, if (ok) "Reported to Admin!" else msg, Toast.LENGTH_SHORT).show(); renderUI() }
            }
        } else { Toast.makeText(this, "Reported locally — Admin sync par review hoga", Toast.LENGTH_SHORT).show() }
    }

    // ================= ONLINE PUBLISH: 2 OPTIONS + PILLAR & LEVEL PICKER =================
    private fun showPublishOnlineDialog(isAdmin: Boolean) {
        val options = arrayOf(
            "📚 Offline Books mein se chunein",
            "📁 Mobile Storage se chunein (TXT / PDF / EPUB)"
        )
        AlertDialog.Builder(this)
            .setTitle("Online Publish — Book kahan se lein?")
            .setItems(options) { _, which ->
                if (which == 0) {
                    val profile = storage.getActiveProfile()
                    val books = storage.getBooksForProfile(profile.id)
                    if (books.isEmpty()) {
                        Toast.makeText(this, "Pehle offline ek book import karein!", Toast.LENGTH_SHORT).show()
                        return@setItems
                    }
                    val titles = books.map { "${it.title} (${it.pillar} • L${it.safeLevel})" }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Select Offline Book")
                        .setItems(titles) { _, bIdx ->
                            val book = books[bIdx]
                            val bookFile = File(storage.getProfileBooksDir(profile.id), "${book.fileName}.txt")
                            val realFile = if (bookFile.exists()) bookFile else File(storage.getProfileBooksDir(profile.id), book.fileName)
                            showOnlinePillarAndLevelDialog(book.title) { chosenTitle, chosenPillar, chosenLevel ->
                                publishFileWithMagnet(realFile, chosenTitle, book.fileName, chosenPillar, chosenLevel, book.contentHash, isAdmin)
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    pendingOnlinePublishIsAdmin = isAdmin
                    startActivityForResult(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "*/*"
                            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/pdf", "application/epub+zip"))
                        },
                        PICK_ONLINE_BOOK_CODE
                    )
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showOnlinePillarAndLevelDialog(
        defaultTitle: String,
        onSelected: (title: String, pillar: String, level: Int) -> Unit
    ) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val titleInput = EditText(this).apply {
            hint = "Book Title"
            setText(defaultTitle)
        }
        val pillarSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, pillarList)
        }
        val levelSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, (1..12).map { "Level $it" })
        }
        l.addView(TextView(this).apply { text = "Book Title:" })
        l.addView(titleInput)
        l.addView(TextView(this).apply { text = "Online Pillar (Category):"; setPadding(0, 16, 0, 0) })
        l.addView(pillarSpinner)
        l.addView(TextView(this).apply { text = "Online Level (1–12):"; setPadding(0, 16, 0, 0) })
        l.addView(levelSpinner)

        AlertDialog.Builder(this)
            .setTitle("Online Library mein kahan rakhein?")
            .setView(l)
            .setPositiveButton("Publish (Magnet)") { _, _ ->
                val finalTitle = titleInput.text.toString().trim().ifEmpty { defaultTitle }
                onSelected(finalTitle, pillarList[pillarSpinner.selectedItemPosition], levelSpinner.selectedItemPosition + 1)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun publishFileWithMagnet(
        bookFile: File,
        title: String,
        fileName: String,
        pillar: String,
        level: Int,
        fallbackHash: String,
        isAdmin: Boolean
    ) {
        val profile = storage.getActiveProfile()
        Toast.makeText(this, "Creating Magnet link...", Toast.LENGTH_SHORT).show()

        torrentNode.createMagnetForFile(bookFile) { magnetUri, infoHash ->
            runOnUiThread {
                val json = onlineIndexJson ?: JSONObject().apply {
                    put("books", JSONArray())
                    put("blockedHashes", JSONArray())
                }
                val arr = json.optJSONArray("books") ?: JSONArray()
                arr.put(JSONObject().apply {
                    put("id", "book_${System.currentTimeMillis()}")
                    put("title", title)
                    put("pillar", pillar)
                    put("fileName", fileName)
                    put("rawUrl", magnetUri)
                    put("contentHash", infoHash.ifBlank { fallbackHash })
                    put("status", if (isAdmin) "approved" else "pending")
                    put("authorKey", profile.name)
                    put("submittedAt", System.currentTimeMillis())
                    put("senderXp", profile.xp)
                    put("bookLevel", level)
                    put("ratingSum", 0)
                    put("ratingCount", 0)
                    put("reportCount", 0)
                })
                json.put("books", arr)
                if (OnlineSyncManager.getAdminToken(this).isNotEmpty()) {
                    OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, "Publish Magnet $title") { ok, res ->
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show()
                            if (ok) {
                                onlineBooks = OnlineSyncManager.parseBooks(json)
                                renderUI()
                            }
                        }
                    }
                } else {
                    Toast.makeText(this, "Magnet created locally! Admin token par sync hoga.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ================= ADMIN PAGE (3 TABS: PENDING / REPORTED / LIVE) =================
    private fun buildAdminPage(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!; val pillBgHex = c["pillBg"]!!
        val token = OnlineSyncManager.getAdminToken(this)
        if (token.isEmpty()) { currentScreen = "ONLINE"; renderUI(); return }

        root.addView(TextView(this).apply { text = "🛡 Admin Verified (••••${token.takeLast(4)})"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(accentHex)); setPadding(24, 18, 24, 18); background = roundedBg(cardHex, 24f, accentHex); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 } })
        root.addView(pillButton("Logout Admin", "#7A2E2E", "#FFFFFF", "#7A2E2E") { getSharedPreferences("RodiyaAdmin", MODE_PRIVATE).edit().remove("gh_token").apply(); currentScreen = "ONLINE"; renderUI() })

        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8; bottomMargin = 14 } }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabRow.addView(orionChip("⏳ Pending", adminTab == "PENDING", accentHex, pillBgHex, textMainHex) { adminTab = "PENDING"; renderUI() })
        tabRow.addView(orionChip("🚩 Reported", adminTab == "REPORTED", accentHex, pillBgHex, textMainHex) { adminTab = "REPORTED"; renderUI() })
        tabRow.addView(orionChip("✅ Live", adminTab == "LIVE", accentHex, pillBgHex, textMainHex) { adminTab = "LIVE"; renderUI() })
        tabScroll.addView(tabRow); root.addView(tabScroll)

        val arr = onlineIndexJson?.optJSONArray("books")
        val filtered = onlineBooks.filter { entry ->
            val reports = run {
                var r = 0
                if (arr != null) for (i in 0 until arr.length()) if (arr.getJSONObject(i).optString("id") == entry.id) r = arr.getJSONObject(i).optInt("reportCount", 0)
                r
            }
            when (adminTab) {
                "PENDING" -> entry.status == "pending"
                "REPORTED" -> reports > 0
                else -> entry.status == "approved"
            }
        }

        if (filtered.isEmpty()) {
            root.addView(TextView(this).apply { text = "Is tab mein abhi koi book nahi hai."; textSize = 13f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER; setPadding(24, 36, 24, 36); background = roundedBg(cardHex, 24f, strokeHex) })
            return
        }

        filtered.forEach { entry ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 20, 24, 20); background = roundedBg(cardHex, 24f, if (entry.status == "pending") accentHex else strokeHex); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 } }
            card.addView(TextView(this).apply { text = entry.title; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
            card.addView(TextView(this).apply { text = getBookStatsText(entry.id).ifBlank { "${entry.pillar} • ${entry.status.uppercase()}" }; textSize = 11f; setTextColor(Color.parseColor(textSubHex)); setPadding(0, 4, 0, 12) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (entry.status != "approved") row.addView(smallBtn("✓ Approve", accentHex, accentHex, "#FFFFFF") { adminChangeBookStatus(entry.id, "approved", "Approve ${entry.title}") })
            row.addView(smallBtn("✕ Block & Remove", cardHex, "#B00020", "#B00020") { adminBlockBookHash(entry.contentHash, "Block ${entry.title}") })
            card.addView(row); root.addView(card)
        }
    }

    private fun adminChangeBookStatus(bookId: String, newStatus: String, msg: String) {
        val json = onlineIndexJson ?: return; val arr = json.optJSONArray("books") ?: return
        for (i in 0 until arr.length()) { val obj = arr.getJSONObject(i); if (obj.optString("id") == bookId) { obj.put("status", newStatus); break } }
        OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, msg) { ok, res -> runOnUiThread { Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show(); if (ok) { onlineBooks = OnlineSyncManager.parseBooks(json); renderUI() } } }
    }

    private fun adminBlockBookHash(hash: String, msg: String) {
        val json = onlineIndexJson ?: return; val blocked = json.optJSONArray("blockedHashes") ?: JSONArray(); blocked.put(hash); json.put("blockedHashes", blocked)
        OnlineSyncManager.updateIndexOnGitHub(this, json, onlineIndexSha, msg) { ok, res -> runOnUiThread { Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show(); if (ok) { onlineBooks = OnlineSyncManager.parseBooks(json); renderUI() } } }
    }

    // ================= READER =================
    private fun buildReaderScreen(root: LinearLayout, c: Map<String, String>) {
        val accentHex = c["accent"]!!; val bc = getBookColors(); val bookBgHex = bc["bg"]!!; val bookTextHex = bc["text"]!!
        if (!isFullScreenReading) {
            val toolScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 } }
            val toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            bookThemeNames.forEachIndexed { idx, name -> toolRow.addView(orionChip(name, idx == bookThemeIdx, accentHex, "#EEEEEE", "#111111") { bookThemeIdx = idx; getSharedPreferences("RodiyaBuddyPrefs", MODE_PRIVATE).edit().putInt("book_theme_idx", idx).apply(); renderUI() }) }
            toolRow.addView(orionChip(if (isAutoScrolling) "⏸ Stop" else "▶ Scroll", isAutoScrolling, accentHex, "#EEEEEE", "#111111") { if (isAutoScrolling) stopAutoScroll() else { isAutoScrolling = true; scrollHandler.post(autoScrollRunnable) }; renderUI() })
            toolRow.addView(orionChip("⛶ Full", false, accentHex, "#EEEEEE", "#111111") { isFullScreenReading = true; renderUI() })
            if (pdfRenderer == null) {
                toolRow.addView(orionChip("A-", false, accentHex, "#EEEEEE", "#111111") { val f = storage.getFontSize(); if (f > 12f) { storage.setFontSize(f - 2f); renderUI() } })
                toolRow.addView(orionChip("A+", false, accentHex, "#EEEEEE", "#111111") { val f = storage.getFontSize(); if (f < 28f) { storage.setFontSize(f + 2f); renderUI() } })
            }
            toolScroll.addView(toolRow); root.addView(toolScroll)
        }
        if (pdfRenderer != null && pdfPageCount > 0) {
            if (!isFullScreenReading) {
                val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 } }
                navRow.addView(smallBtn("← Prev", "#EEEEEE", accentHex, "#111111") { if (pdfPageIndex > 0) { pdfPageIndex--; renderUI() } })
                navRow.addView(TextView(this).apply { text = "Page ${pdfPageIndex + 1} / $pdfPageCount"; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(bookTextHex)); gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
                navRow.addView(smallBtn("Next →", "#EEEEEE", accentHex, "#111111") { if (pdfPageIndex < pdfPageCount - 1) { pdfPageIndex++; renderUI() } })
                root.addView(navRow)
            }
            val page = pdfRenderer!!.openPage(pdfPageIndex); val w = (resources.displayMetrics.widthPixels - 40).coerceAtLeast(400); val h = (w * page.height) / page.width
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bmp.eraseColor(Color.WHITE); page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); page.close()
            root.addView(ImageView(this).apply {
                setImageBitmap(bmp); adjustViewBounds = true; layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 20 }
                when (bookThemeNames[bookThemeIdx]) {
                    "Sepia" -> colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(0.96f, 0f, 0f, 0f, 0f, 0f, 0.90f, 0f, 0f, 0f, 0f, 0f, 0.78f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
                    "Mint" -> colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(0.88f, 0f, 0f, 0f, 0f, 0f, 0.96f, 0f, 0f, 0f, 0f, 0f, 0.89f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
                    "Night" -> colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
                }
                setOnClickListener { if (isFullScreenReading) { isFullScreenReading = false; renderUI() } }
            })
        } else {
            val tv = TextView(this).apply { textSize = storage.getFontSize(); setLineSpacing(12f, 1.4f); setTextColor(Color.parseColor(bookTextHex)); setBackgroundColor(Color.parseColor(bookBgHex)); setPadding(24, 24, 24, 36); movementMethod = LinkMovementMethod.getInstance(); highlightColor = Color.parseColor("#334F46E5") }
            val ss = SpannableString(selectedBookContent)
            Regex("[A-Za-z\\u0900-\\u097F]+").findAll(selectedBookContent).forEach { m ->
                val word = m.value
                ss.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) { showWordMeaningPopup(word) }
                    override fun updateDrawState(ds: TextPaint) { ds.isUnderlineText = false; ds.color = Color.parseColor(bookTextHex) }
                }, m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            tv.text = ss; tv.setOnClickListener { if (isFullScreenReading) { isFullScreenReading = false; renderUI() } }; root.addView(tv)
        }
        if (!isFullScreenReading) root.addView(pillButton("✓ Finish & Rate Book (+50 XP)", accentHex, "#FFFFFF", accentHex) { showRatingDialog() })
    }

    private fun showWordMeaningPopup(word: String) {
        val meaning = dictionary.lookup(word); val input = EditText(this).apply { hint = "Apna meaning likhein"; setText(meaning) }
        AlertDialog.Builder(this).setTitle(word).setMessage(if (meaning.isNotEmpty()) meaning else "Meaning nahi mila — neeche likhkar Save karein:").setView(input)
            .setPositiveButton("Save Meaning") { _, _ -> val m = input.text.toString().trim(); if (m.isNotEmpty()) { dictionary.addOrUpdateWord(word, m); Toast.makeText(this, "Saved: $word", Toast.LENGTH_SHORT).show() } }
            .setNegativeButton("Close", null).show()
    }

    // ================= PROFILES & BACKUP =================
    private fun buildProfilesScreen(root: LinearLayout, c: Map<String, String>) {
        val cardHex = c["card"]!!; val strokeHex = c["stroke"]!!; val textMainHex = c["textMain"]!!; val textSubHex = c["textSub"]!!; val accentHex = c["accent"]!!
        val activeId = storage.getActiveProfileId()
        storage.getProfiles().forEach { p ->
            val isActive = p.id == activeId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(28, 22, 28, 22); background = roundedBg(cardHex, 26f, if (isActive) accentHex else strokeHex)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
                setOnClickListener { storage.setActiveProfileId(p.id); currentScreen = "HOME"; renderUI() }
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            col.addView(TextView(this).apply { text = (if (isActive) "${p.name} (Active)" else p.name) + if (p.hasDiamondBadge) " 💎" else ""; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
            col.addView(TextView(this).apply { text = "Lvl ${p.level}/12 • ${p.xp} XP • ${p.nodePoints} NP"; textSize = 11f; setTextColor(Color.parseColor(textSubHex)) })
            card.addView(col); root.addView(card)
        }
        root.addView(pillButton("＋ Create New Profile", accentHex, "#FFFFFF", accentHex) { showCreateProfileDialog() })
        root.addView(pillButton("📖 Import Dictionary (.txt / .json)", cardHex, accentHex, accentHex) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, PICK_DICT_CODE) })
        root.addView(pillButton("💾 Export Backup (.rodiya)", cardHex, textMainHex, strokeHex) { try { Toast.makeText(this, "Saved: ${storage.exportAllProfilesToRodiya().name}", Toast.LENGTH_LONG).show() } catch (e: Exception) { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show() } })
        root.addView(pillButton("📂 Restore Backup (.rodiya)", cardHex, accentHex, accentHex) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, PICK_RESTORE_CODE) })
    }

    // ================= HELPERS =================
    private fun buildBookRowCard(profileId: String, book: BookMeta, cardHex: String, strokeHex: String, textMainHex: String, accentHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(26, 20, 26, 20); background = roundedBg(cardHex, 26f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
            setOnClickListener { openBookInReader(profileId, book) }
            val info = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            info.addView(TextView(this@MainActivity).apply { text = book.title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)) })
            info.addView(TextView(this@MainActivity).apply { text = "Lvl ${book.safeLevel}/12 • ${book.pillar}"; textSize = 11f; setTextColor(Color.parseColor(accentHex)) })
            addView(info)
            addView(TextView(this@MainActivity).apply { text = "📤"; textSize = 17f; setPadding(14, 8, 12, 8); setOnClickListener { showShareBookDialog(book) } })
            addView(TextView(this@MainActivity).apply { text = "🗑"; textSize = 16f; setPadding(12, 8, 8, 8); setOnClickListener { storage.deleteBookFromProfile(profileId, book.fileName); renderUI() } })
        }
    }

    private fun openBookInReader(profileId: String, book: BookMeta) {
        closePdfRenderer(); isFullScreenReading = false; isOnlineTempReading = false; selectedBookFileName = book.fileName; selectedBookTitle = book.title
        selectedBookContent = storage.readBookContent(profileId, book.fileName)
        if (selectedBookContent.startsWith("PDF_FILE:")) {
            val f = File(selectedBookContent.removePrefix("PDF_FILE:").trim())
            if (f.exists()) { try { pdfFd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); pdfRenderer = PdfRenderer(pdfFd!!); pdfPageCount = pdfRenderer!!.pageCount; pdfPageIndex = 0 } catch (_: Exception) {} }
        }
        currentScreen = "READER"; readerStartTime = System.currentTimeMillis(); renderUI()
    }

    private fun showCreateProfileDialog() {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val n = EditText(this).apply { hint = "Full Name" }; val d = EditText(this).apply { hint = "DOB" }; val cl = EditText(this).apply { hint = "Class" }; val m = EditText(this).apply { hint = "Mobile" }
        listOf(n, d, cl, m).forEach { l.addView(it) }
        AlertDialog.Builder(this).setTitle("New Profile").setView(l).setPositiveButton("Create") { _, _ -> if (n.text.toString().isNotBlank()) { storage.createProfile(n.text.toString(), d.text.toString(), cl.text.toString(), m.text.toString()); renderUI() } }.setNegativeButton("Cancel", null).show()
    }

    private fun showAdminTokenDialog() {
        val input = EditText(this).apply { hint = "Paste GitHub Token" }
        AlertDialog.Builder(this).setTitle("Admin Login").setView(input).setPositiveButton("Login") { _, _ ->
            val t = input.text.toString().trim(); if (t.isNotEmpty()) { getSharedPreferences("RodiyaAdmin", MODE_PRIVATE).edit().putString("gh_token", t).apply(); currentScreen = "ADMIN"; renderUI() }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun showRatingDialog() {
        val elapsedSec = ((System.currentTimeMillis() - readerStartTime) / 1000L)
        if (elapsedSec < 30L) { Toast.makeText(this, "Pehle kam se kam 30 second padhein!", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Rate (+50 XP)").setItems(arrayOf("⭐ 1", "⭐⭐ 2", "⭐⭐⭐ 3", "⭐⭐⭐⭐ 4", "⭐⭐⭐⭐⭐ 5")) { _, which ->
            val p = storage.getActiveProfile(); val wc = if (pdfRenderer != null) pdfPageCount * 200 else selectedBookContent.split("\\s+".toRegex()).size
            p.lastWpm = ((wc * 60) / elapsedSec.toInt()).coerceIn(20, 450); p.minutesToday += (elapsedSec / 60L).toInt().coerceAtLeast(1); p.xp += 50; storage.updateActiveProfile(p)
            if (selectedBookFileName.isNotEmpty()) storage.rateBook(p, selectedBookFileName, which + 1)
            stopAutoScroll(); closePdfRenderer(); isFullScreenReading = false; isOnlineTempReading = false; readerStartTime = 0L; currentScreen = "HOME"; renderUI()
        }.setNegativeButton("Skip", null).show()
    }

    private fun launchBookPicker() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/pdf", "application/epub+zip")) }, PICK_BOOK_CODE)
    }

    private fun showSubjectAndLevelDialog(onSelected: (subject: String, level: Int) -> Unit) {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 20, 40, 10) }
        val s = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, localSubjects) }
        val lv = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, (1..12).map { "Level $it" }) }
        l.addView(TextView(this).apply { text = "Subject:" }); l.addView(s); l.addView(TextView(this).apply { text = "Level (1–12):"; setPadding(0, 16, 0, 0) }); l.addView(lv)
        AlertDialog.Builder(this).setTitle("Book Subject & Level").setView(l).setPositiveButton("Save") { _, _ -> onSelected(localSubjects[s.selectedItemPosition], lv.selectedItemPosition + 1) }.setNegativeButton("Cancel", null).show()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            when (requestCode) {
                PICK_BOOK_CODE -> {
                    val fileName = getFileName(uri) ?: "Book_${System.currentTimeMillis()}.txt"
                    val lower = fileName.lowercase(); val profile = storage.getActiveProfile()
                    showSubjectAndLevelDialog { chosenSubject, chosenLevel ->
                        when {
                            lower.endsWith(".epub") -> { val text = BookParser.extractEpubText(this, uri); storage.addBookToProfile(profile.id, fileName, text, chosenSubject, p2p.sha256(text), "approved", chosenLevel) }
                            lower.endsWith(".pdf") -> { val saved = BookParser.copyPdfToProfile(this, uri, storage.getProfileBooksDir(profile.id), fileName); if (saved != null) storage.addBookToProfile(profile.id, fileName, "PDF_FILE:${saved.absolutePath}", chosenSubject, p2p.sha256(fileName), "approved", chosenLevel) }
                            else -> { val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""; if (content.isNotBlank()) storage.addBookToProfile(profile.id, fileName, content, chosenSubject, p2p.sha256(content), "approved", chosenLevel) }
                        }
                        renderUI()
                    }
                }
                PICK_ONLINE_BOOK_CODE -> {
                    val fileName = getFileName(uri) ?: "OnlineBook_${System.currentTimeMillis()}.txt"
                    val lower = fileName.lowercase()
                    val tempDir = File(filesDir, "online_uploads").apply { if (!exists()) mkdirs() }
                    val outFile = File(tempDir, fileName)
                    val hash = when {
                        lower.endsWith(".epub") -> {
                            val text = BookParser.extractEpubText(this, uri)
                            outFile.writeText(text)
                            p2p.sha256(text)
                        }
                        lower.endsWith(".pdf") -> {
                            val saved = BookParser.copyPdfToProfile(this, uri, tempDir, fileName)
                            if (saved != null) p2p.sha256(fileName) else ""
                        }
                        else -> {
                            val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                            if (content.isNotBlank()) outFile.writeText(content)
                            p2p.sha256(content)
                        }
                    }
                    if (!outFile.exists()) {
                        Toast.makeText(this, "File read nahi ho saki", Toast.LENGTH_SHORT).show()
                        return
                    }
                    showOnlinePillarAndLevelDialog(fileName.substringBeforeLast(".")) { chosenTitle, chosenPillar, chosenLevel ->
                        publishFileWithMagnet(outFile, chosenTitle, fileName, chosenPillar, chosenLevel, hash, pendingOnlinePublishIsAdmin)
                    }
                }
                PICK_DICT_CODE -> { val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""; Toast.makeText(this, "${dictionary.importFromText(content)} words imported!", Toast.LENGTH_LONG).show(); renderUI() }
                PICK_RESTORE_CODE -> { val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""; if (content.isNotBlank()) { storage.restoreAllProfilesFromRodiya(content); currentScreen = "HOME"; renderUI() } }
            }
        } catch (e: Exception) { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show() }
    }

    private fun getFileName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (idx != -1) return c.getString(idx) } }
        return null
    }

    private fun orionChip(label: String, isActive: Boolean, accentHex: String, inactiveBg: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(if (isActive) "#FFFFFF" else textHex))
            setPadding(30, 16, 30, 16); background = roundedBg(if (isActive) accentHex else inactiveBg, 999f, if (isActive) accentHex else "#DCD6F7")
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = 12 }
            setOnClickListener { onClick() }
        }
    }

    private fun pillButton(label: String, bgHex: String, textHex: String, strokeHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textHex)); gravity = Gravity.CENTER
            setPadding(0, 22, 0, 22); background = roundedBg(bgHex, 999f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 12 }
            setOnClickListener { onClick() }
        }
    }

    private fun createStatPill(label: String, value: String, bgHex: String, strokeHex: String, textMainHex: String, textSubHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(12, 14, 12, 14); background = roundedBg(bgHex, 24f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(5, 0, 5, 0) }
            addView(TextView(this@MainActivity).apply { text = value; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textMainHex)); gravity = Gravity.CENTER })
            addView(TextView(this@MainActivity).apply { text = label; textSize = 10f; setTextColor(Color.parseColor(textSubHex)); gravity = Gravity.CENTER })
        }
    }

    private fun smallBtn(label: String, bgHex: String, strokeHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor(textHex))
            setPadding(24, 12, 24, 12); background = roundedBg(bgHex, 999f, strokeHex)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = 8; rightMargin = 8 }
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBg(bgColor: String, radius: Float, strokeColor: String): GradientDrawable {
        return GradientDrawable().apply { setColor(Color.parseColor(bgColor)); cornerRadius = radius; setStroke(2, Color.parseColor(strokeColor)) }
    }
}
