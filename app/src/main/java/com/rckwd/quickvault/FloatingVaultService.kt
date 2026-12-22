package com.rckwd.quickvault

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingVaultService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var store: VaultStore
    private lateinit var prefsStore: PrefsStore

    private var bubbleView: View? = null
    private var panelView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null

    private var currentCat: VaultCategory = VaultCategory.PIN
    private var searchQuery: String = ""
    private var activeItem: VaultItem? = null
    private var isAdding: Boolean = false

    private var bodyContainer: LinearLayout? = null
    private var tabsContainer: LinearLayout? = null
    private var headerTitle: TextView? = null

    companion object {
        const val ACTION_START = "com.rckwd.quickvault.START"
        const val ACTION_STOP = "com.rckwd.quickvault.STOP"
        const val ACTION_REFRESH_STYLE = "com.rckwd.quickvault.REFRESH_STYLE"
        const val CHANNEL_ID = "quickvault_overlay"
        var isRunning = false
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        store = VaultStore(this)
        prefsStore = PrefsStore(this)
        currentCat = VaultCategory.fromKey(prefsStore.load().lastCategory)
        startInForeground()
        showBubble()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_STYLE -> {
                applyBubbleStyle()
                if (panelView != null) {
                    applyPanelAlpha()
                    renderPanelBody()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        removePanel()
        removeBubble()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "QuickVault Floating", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, FloatingVaultService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setContentTitle("QuickVault Aktif")
            .setContentText("Ketuk gelembung untuk Akses Cepat file & belanja")
            .setContentIntent(openIntent)
            .addAction(0, "Tutup", stopIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1001, notif)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundBg(color: Int, radiusDp: Int, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun showBubble() {
        if (bubbleView != null) return
        val prefs = prefsStore.load()
        val sizePx = dp(prefs.bubbleSizeDp)

        val root = FrameLayout(this)
        val tv = TextView(this).apply {
            text = "QV"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundBg(parseColorSafe(prefs.bubbleColorHex, Color.parseColor("#2563EB")), 999, Color.parseColor("#66FFFFFF"), 2)
        }
        root.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.alpha = prefs.bubbleAlphaPct / 100f

        val params = WindowManager.LayoutParams(
            sizePx, sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - sizePx - dp(12)
            y = resources.displayMetrics.heightPixels / 3
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        root.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    wm.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) togglePanel()
                    true
                }
                else -> false
            }
        }

        bubbleParams = params
        bubbleView = root
        wm.addView(root, params)
    }

    private fun applyBubbleStyle() {
        val prefs = prefsStore.load()
        val bv = bubbleView as? FrameLayout ?: return
        val bp = bubbleParams ?: return
        val sizePx = dp(prefs.bubbleSizeDp)
        bp.width = sizePx
        bp.height = sizePx
        bv.alpha = prefs.bubbleAlphaPct / 100f
        val tv = bv.getChildAt(0) as? TextView
        tv?.background = roundBg(parseColorSafe(prefs.bubbleColorHex, Color.parseColor("#2563EB")), 999, Color.parseColor("#66FFFFFF"), 2)
        runCatching { wm.updateViewLayout(bv, bp) }
    }

    private fun applyPanelAlpha() {
        val prefs = prefsStore.load()
        panelView?.alpha = prefs.panelAlphaPct / 100f
    }

    private fun removeBubble() {
        bubbleView?.let { runCatching { wm.removeView(it) } }
        bubbleView = null
    }

    private fun togglePanel() {
        if (panelView != null) removePanel() else showPanel()
    }

    private fun removePanel() {
        panelView?.let { runCatching { wm.removeView(it) } }
        panelView = null
        activeItem = null
        isAdding = false
    }

    private fun showPanel() {
        if (panelView != null) return
        val dm = resources.displayMetrics
        val panelW = (dm.widthPixels * 0.92f).toInt().coerceAtMost(dp(420))
        val panelH = (dm.heightPixels * 0.60f).toInt().coerceAtLeast(dp(360))
        val prefs = prefsStore.load()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(Color.parseColor("#0F172A"), 16, Color.parseColor("#334155"), 1)
            alpha = prefs.panelAlphaPct / 100f
        }

        // Draggable Header (File Explorer style title bar)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(10), dp(10))
            background = roundBg(Color.parseColor("#1E293B"), 16)
        }
        val titleTv = TextView(this).apply {
            text = "QuickVault · Akses Cepat"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTitle = titleTv

        val btnApp = makeMiniBtn("APP", "#334155") {
            removePanel()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        }
        val btnMin = makeMiniBtn("–", "#334155") { removePanel() }
        header.addView(titleTv)
        header.addView(btnApp)
        header.addView(spaceW(6))
        header.addView(btnMin)
        card.addView(header)

        // Quick Access category tabs row
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        tabsContainer = tabs
        card.addView(tabs)

        // Scrollable Body
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(12))
        }
        bodyContainer = body
        scroll.addView(body)
        card.addView(scroll)

        // Focusable so search/add EditText works inside floating overlay
        val params = WindowManager.LayoutParams(
            panelW, panelH,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (dm.heightPixels * 0.14f).toInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        header.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = params.x; sy = params.y; tx = ev.rawX; ty = ev.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = sx + (ev.rawX - tx).toInt()
                    params.y = sy + (ev.rawY - ty).toInt()
                    wm.updateViewLayout(card, params)
                    true
                }
                else -> false
            }
        }

        panelParams = params
        panelView = card
        wm.addView(card, params)
        renderTabs()
        renderPanelBody()
    }

    private fun renderTabs() {
        val tc = tabsContainer ?: return
        tc.removeAllViews()
        VaultCategory.values().forEach { cat ->
            val selected = cat == currentCat && activeItem == null && !isAdding
            val b = TextView(this).apply {
                text = "${cat.icon} ${cat.shortLabel}"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = roundBg(
                    if (selected) Color.parseColor("#2563EB") else Color.parseColor("#1E293B"),
                    8,
                    if (selected) Color.parseColor("#60A5FA") else Color.parseColor("#334155"),
                    1
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (cat != VaultCategory.TXT) dp(5) else 0
                }
                setOnClickListener {
                    currentCat = cat
                    activeItem = null
                    isAdding = false
                    prefsStore.saveLastCategory(cat.key)
                    renderTabs()
                    renderPanelBody()
                }
            }
            tc.addView(b)
        }
    }

    private fun renderPanelBody() {
        val body = bodyContainer ?: return
        body.removeAllViews()
        val item = activeItem
        when {
            isAdding -> renderAddForm(body)
            item != null && item.type == ItemType.CHECKLIST -> renderChecklistDetail(body, item)
            item != null -> renderTextDetail(body, item)
            else -> renderExplorerList(body)
        }
    }

    private fun renderExplorerList(body: LinearLayout) {
        headerTitle?.text = "QuickVault · ${currentCat.label}"

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val rowsWrap = LinearLayout(this).apply {
            tag = "rowsWrap"
            orientation = LinearLayout.VERTICAL
        }
        val search = EditText(this).apply {
            hint = "Cari file / link / belanja..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setText(searchQuery)
            textSize = 12f
            setSingleLine(true)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = roundBg(Color.parseColor("#1E293B"), 8, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString().orEmpty()
                    renderListRowsOnly(rowsWrap)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        val addBtn = makeActionBtn("+ Baru", "#16A34A") {
            isAdding = true
            renderTabs()
            renderPanelBody()
        }
        bar.addView(search)
        bar.addView(spaceW(6))
        bar.addView(addBtn)
        body.addView(bar)
        body.addView(rowsWrap)
        renderListRowsOnly(rowsWrap)
    }

    private fun renderListRowsOnly(listWrap: LinearLayout) {
        listWrap.removeAllViews()
        val q = searchQuery.trim().lowercase()
        val all = store.listItems()
        val filtered = all.filter {
            val catOk = (currentCat == VaultCategory.PIN && it.pinned) || it.category == currentCat
            if (q.isNotEmpty()) it.title.lowercase().contains(q) else catOk
        }

        if (filtered.isEmpty()) {
            listWrap.addView(TextView(this).apply {
                text = if (q.isNotEmpty()) "Tidak ada hasil untuk \"$q\"."
                else "Belum ada item di ${currentCat.shortLabel}.\nKlik + Baru untuk menambah."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(24), dp(12), dp(24))
            })
            return
        }

        filtered.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(8), dp(9))
                background = roundBg(Color.parseColor("#1E293B"), 10, Color.parseColor("#334155"), 1)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            val badgeIcon = if (item.type == ItemType.CHECKLIST) "☑" else item.category.icon
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    activeItem = item
                    renderTabs()
                    renderPanelBody()
                }
            }
            info.addView(TextView(this).apply {
                text = "$badgeIcon ${if (item.pinned) "★ " else ""}${item.title}"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val subText = if (item.type == ItemType.CHECKLIST) {
                val lines = store.parseChecklist(store.readContent(item.id)).filterNot { it.isHeader }
                val done = lines.count { it.checked }
                "$done/${lines.size} diceklis · ${store.formatDate(item.updatedAt)}"
            } else {
                "${item.category.shortLabel} · ${store.formatSize(item.sizeBytes)} · ${store.formatDate(item.updatedAt)}"
            }
            info.addView(TextView(this).apply {
                text = subText
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 10.5f
                maxLines = 1
            })
            row.addView(info)

            if (item.type == ItemType.TEXT) {
                val copyBtn = makeMiniBtn("COPY", "#2563EB") {
                    store.copySafe(item.title, store.readContent(item.id))
                }
                row.addView(spaceW(6))
                row.addView(copyBtn)
            } else {
                val openBtn = makeMiniBtn("BUKA", "#0D9488") {
                    activeItem = item
                    renderTabs()
                    renderPanelBody()
                }
                row.addView(spaceW(6))
                row.addView(openBtn)
            }
            listWrap.addView(row)
        }
    }

    private fun renderChecklistDetail(body: LinearLayout, item: VaultItem) {
        headerTitle?.text = "☑ ${item.title}"
        val lines = store.parseChecklist(store.readContent(item.id))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        topBar.addView(makeMiniBtn("← Kembali", "#334155") {
            activeItem = null; renderTabs(); renderPanelBody()
        })
        topBar.addView(spaceW(6))
        topBar.addView(makeMiniBtn("Copy Sisa", "#2563EB") {
            val rest = store.formatUncheckedOnly(lines)
            if (rest.isBlank()) Toast.makeText(this, "Semua sudah diceklis!", Toast.LENGTH_SHORT).show()
            else store.copySafe("Sisa ${item.title}", rest)
        })
        topBar.addView(spaceW(6))
        topBar.addView(makeMiniBtn("Reset", "#D97706") {
            val reset = lines.map { if (it.isHeader) it else it.copy(checked = false) }
            store.updateContent(item.id, store.serializeChecklist(reset))
            renderPanelBody()
        })
        topBar.addView(spaceW(6))
        topBar.addView(makeMiniBtn(if (item.pinned) "Unpin" else "Pin", "#475569") {
            val np = store.togglePin(item.id)
            activeItem = item.copy(pinned = np)
            renderPanelBody()
        })
        body.addView(topBar)

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val etNew = EditText(this).apply {
            hint = "Tambah item (# Judul utk grup)..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 12f
            setSingleLine(true)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundBg(Color.parseColor("#1E293B"), 8, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnAdd = makeMiniBtn("+ Tambah", "#16A34A") {
            val t = etNew.text.toString().trim()
            if (t.isNotEmpty()) {
                val nl = if (t.startsWith("#")) ChecklistLine(true, t.removePrefix("#").trim()) else ChecklistLine(false, t, false)
                lines.add(nl)
                store.updateContent(item.id, store.serializeChecklist(lines))
                renderPanelBody()
            }
        }
        addRow.addView(etNew)
        addRow.addView(spaceW(6))
        addRow.addView(btnAdd)
        body.addView(addRow)

        lines.forEachIndexed { idx, ln ->
            if (ln.isHeader) {
                body.addView(TextView(this).apply {
                    text = ln.text
                    setTextColor(Color.parseColor("#38BDF8"))
                    textSize = 12.5f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                })
            } else {
                val cb = CheckBox(this).apply {
                    text = ln.text
                    isChecked = ln.checked
                    textSize = 12.5f
                    setTextColor(if (ln.checked) Color.parseColor("#64748B") else Color.WHITE)
                    paintFlags = if (ln.checked) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                    setOnCheckedChangeListener { _, isChecked ->
                        lines[idx] = ln.copy(checked = isChecked)
                        setTextColor(if (isChecked) Color.parseColor("#64748B") else Color.WHITE)
                        paintFlags = if (isChecked) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                        store.updateContent(item.id, store.serializeChecklist(lines))
                    }
                }
                body.addView(cb)
            }
        }

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        footer.addView(makeMiniBtn("Export .txt", "#334155") { store.exportAndShare(item) })
        footer.addView(spaceW(6))
        footer.addView(makeMiniBtn("Hapus", "#DC2626") {
            store.deleteItem(item.id)
            activeItem = null
            renderTabs(); renderPanelBody()
        })
        body.addView(footer)
    }

    private fun renderTextDetail(body: LinearLayout, item: VaultItem) {
        headerTitle?.text = "${item.category.icon} ${item.title}"
        val content = store.readContent(item.id)
        val totalLines = content.lines().size

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        topBar.addView(makeMiniBtn("← Kembali", "#334155") {
            activeItem = null; renderTabs(); renderPanelBody()
        })
        topBar.addView(spaceW(5))
        topBar.addView(makeMiniBtn("COPY", "#2563EB") {
            store.copySafe(item.title, content)
        })
        topBar.addView(spaceW(5))
        topBar.addView(makeMiniBtn("EXPORT", "#0D9488") {
            store.exportAndShare(item)
        })
        topBar.addView(spaceW(5))
        topBar.addView(makeMiniBtn(if (item.pinned) "Unpin" else "Pin", "#475569") {
            val np = store.togglePin(item.id)
            activeItem = item.copy(pinned = np)
            renderPanelBody()
        })
        body.addView(topBar)

        body.addView(TextView(this).apply {
            text = "${store.formatSize(item.sizeBytes)} · $totalLines baris · ${store.formatDate(item.updatedAt)}"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10.5f
            setPadding(0, 0, 0, dp(6))
        })

        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val etFrom = EditText(this).apply {
            hint = "1"; setHintTextColor(Color.parseColor("#64748B")); setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER; textSize = 11f
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundBg(Color.parseColor("#1E293B"), 6, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val etTo = EditText(this).apply {
            hint = "$totalLines"; setHintTextColor(Color.parseColor("#64748B")); setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER; textSize = 11f
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundBg(Color.parseColor("#1E293B"), 6, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rangeRow.addView(TextView(this).apply { text = "Baris "; setTextColor(Color.parseColor("#CBD5E1")); textSize = 11f })
        rangeRow.addView(etFrom)
        rangeRow.addView(TextView(this).apply { text = " - "; setTextColor(Color.parseColor("#CBD5E1")); textSize = 11f })
        rangeRow.addView(etTo)
        rangeRow.addView(spaceW(6))
        rangeRow.addView(makeMiniBtn("Copy Baris", "#4F46E5") {
            val allLines = content.lines()
            val f = (etFrom.text.toString().toIntOrNull() ?: 1).coerceIn(1, maxOf(1, allLines.size))
            val t = (etTo.text.toString().toIntOrNull() ?: allLines.size).coerceIn(f, maxOf(f, allLines.size))
            val slice = allLines.subList(f - 1, t).joinToString("\n")
            store.copySafe("${item.title} ($f-$t)", slice)
        })
        body.addView(rangeRow)

        val previewText = if (content.length > 20000) {
            content.take(20000) + "\n\n... (preview dipotong di 20.000 karakter · file asli UTUH ${store.formatSize(item.sizeBytes)})"
        } else content

        body.addView(TextView(this).apply {
            text = previewText
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = roundBg(Color.parseColor("#020617"), 8, Color.parseColor("#334155"), 1)
        })

        val foot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        foot.addView(makeMiniBtn("+ Append Clipboard", "#16A34A") {
            val clip = store.getClipboardText()
            if (clip.isBlank()) Toast.makeText(this, "Clipboard kosong!", Toast.LENGTH_SHORT).show()
            else {
                val sz = store.appendContent(item.id, clip)
                activeItem = item.copy(sizeBytes = sz)
                Toast.makeText(this, "Berhasil ditambahkan (${store.formatSize(sz)})", Toast.LENGTH_SHORT).show()
                renderPanelBody()
            }
        })
        foot.addView(spaceW(6))
        foot.addView(makeMiniBtn("Hapus", "#DC2626") {
            store.deleteItem(item.id)
            activeItem = null
            renderTabs(); renderPanelBody()
        })
        body.addView(foot)
    }

    private fun renderAddForm(body: LinearLayout) {
        headerTitle?.text = "QuickVault · Tambah Baru"
        var chosenCat = if (currentCat == VaultCategory.PIN) VaultCategory.TXT else currentCat
        var chosenType = if (chosenCat == VaultCategory.BELANJA) ItemType.CHECKLIST else ItemType.TEXT

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        topBar.addView(makeMiniBtn("← Batal", "#334155") {
            isAdding = false; renderTabs(); renderPanelBody()
        })
        body.addView(topBar)

        val etTitle = EditText(this).apply {
            hint = "Nama file / judul (mis: Belanja Senin / Token GitHub)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 12f
            setSingleLine(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundBg(Color.parseColor("#1E293B"), 8, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        body.addView(etTitle)

        val catRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val catBtns = mutableListOf<TextView>()
        val selectableCats = listOf(VaultCategory.BELANJA, VaultCategory.LINK, VaultCategory.TXT)
        fun refreshCatBtns() {
            selectableCats.forEachIndexed { i, c ->
                val sel = c == chosenCat
                catBtns[i].background = roundBg(if (sel) Color.parseColor("#2563EB") else Color.parseColor("#1E293B"), 8)
                catBtns[i].setTextColor(if (sel) Color.WHITE else Color.parseColor("#CBD5E1"))
            }
        }
        selectableCats.forEach { c ->
            val tv = TextView(this).apply {
                text = "${c.icon} ${c.shortLabel}"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                setOnClickListener {
                    chosenCat = c
                    chosenType = if (c == VaultCategory.BELANJA) ItemType.CHECKLIST else ItemType.TEXT
                    refreshCatBtns()
                }
            }
            catBtns.add(tv)
            catRow.addView(tv)
        }
        refreshCatBtns()
        body.addView(catRow)

        val etContent = EditText(this).apply {
            hint = "Isi teks / link / kode / paste daftar belanja..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 12f
            minLines = 5
            gravity = Gravity.TOP
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundBg(Color.parseColor("#020617"), 8, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        body.addView(etContent)

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(makeActionBtn("Paste Clipboard", "#334155") {
            val clip = store.getClipboardText()
            if (clip.isBlank()) Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show()
            else etContent.setText(clip)
        })
        btns.addView(spaceW(8))
        btns.addView(makeActionBtn("Simpan", "#16A34A") {
            val cText = etContent.text.toString()
            if (cText.isBlank()) {
                Toast.makeText(this, "Isi belum boleh kosong", Toast.LENGTH_SHORT).show()
                return@makeActionBtn
            }
            val saved = store.createItem(
                title = etTitle.text.toString(),
                category = chosenCat,
                type = chosenType,
                content = cText,
                pinned = currentCat == VaultCategory.PIN
            )
            isAdding = false
            activeItem = saved
            currentCat = saved.category
            renderTabs()
            renderPanelBody()
        })
        body.addView(btns)
    }

    private fun makeMiniBtn(label: String, hex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = roundBg(Color.parseColor(hex), 7)
            setOnClickListener { onClick() }
        }
    }

    private fun makeActionBtn(label: String, hex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11.5f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundBg(Color.parseColor(hex), 8)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { onClick() }
        }
    }

    private fun spaceW(dpVal: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(dpVal), 1)
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
}
