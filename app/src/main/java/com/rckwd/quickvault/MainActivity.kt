package com.rckwd.quickvault

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var store: VaultStore
    private lateinit var prefsStore: PrefsStore

    private var activeTab: String = "FILES" // "FILES" | "FLOATING"
    private var currentCat: VaultCategory = VaultCategory.PIN
    private var searchQuery: String = ""
    private var selectedItem: VaultItem? = null

    private lateinit var bodyContainer: LinearLayout
    private lateinit var tabFilesBtn: TextView
    private lateinit var tabFloatBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = VaultStore(this)
        prefsStore = PrefsStore(this)
        currentCat = VaultCategory.fromKey(prefsStore.load().lastCategory)

        buildRootUi()
        handleShareIntent(intent)
        render()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun handleShareIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            if (sharedText.isNotBlank()) {
                showAddDialog(prefillTitle = subject, prefillContent = sharedText)
            }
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

    private fun buildRootUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(12))
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "QuickVault"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        })
        titleCol.addView(TextView(this).apply {
            text = "Akses Cepat File TXT · Belanja · Link & Kode"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
        })
        header.addView(titleCol)
        header.addView(makeBtn("+ Tambah", "#16A34A") { showAddDialog() })
        root.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        bodyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(18))
        }
        scroll.addView(bodyContainer)
        root.addView(scroll)

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        tabFilesBtn = TextView(this).apply {
            text = "📁 File Manager"
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            setOnClickListener { activeTab = "FILES"; selectedItem = null; render() }
        }
        tabFloatBtn = TextView(this).apply {
            text = "🫧 Floating & Set"
            gravity = Gravity.CENTER
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { activeTab = "FLOATING"; selectedItem = null; render() }
        }
        nav.addView(tabFilesBtn)
        nav.addView(tabFloatBtn)
        root.addView(nav)

        setContentView(root)
    }

    private fun render() {
        tabFilesBtn.background = roundBg(Color.parseColor(if (activeTab == "FILES") "#2563EB" else "#0F172A"), 10)
        tabFilesBtn.setTextColor(Color.parseColor(if (activeTab == "FILES") "#FFFFFF" else "#94A3B8"))
        tabFloatBtn.background = roundBg(Color.parseColor(if (activeTab == "FLOATING") "#2563EB" else "#0F172A"), 10)
        tabFloatBtn.setTextColor(Color.parseColor(if (activeTab == "FLOATING") "#FFFFFF" else "#94A3B8"))

        bodyContainer.removeAllViews()
        val item = selectedItem
        when {
            activeTab == "FLOATING" -> renderFloatingTab()
            item != null && item.type == ItemType.CHECKLIST -> renderChecklistScreen(item)
            item != null -> renderTextScreen(item)
            else -> renderFileManagerTab()
        }
    }

    private fun renderFileManagerTab() {
        val statusBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundBg(Color.parseColor("#1E293B"), 12, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val running = FloatingVaultService.isRunning
        statusBar.addView(TextView(this).apply {
            text = if (running) "● Floating Aktif di layar" else "○ Floating belum nyala"
            setTextColor(Color.parseColor(if (running) "#4ADE80" else "#CBD5E1"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        statusBar.addView(makeBtn(if (running) "Matikan" else "Nyalakan", if (running) "#DC2626" else "#2563EB") {
            if (running) stopFloating() else startFloating()
        })
        bodyContainer.addView(statusBar)

        val catRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        VaultCategory.values().forEach { cat ->
            val sel = cat == currentCat
            catRow.addView(TextView(this).apply {
                text = "${cat.icon} ${cat.shortLabel}"
                textSize = 11.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (sel) Color.WHITE else Color.parseColor("#CBD5E1"))
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = roundBg(Color.parseColor(if (sel) "#2563EB" else "#1E293B"), 10, Color.parseColor(if (sel) "#60A5FA" else "#334155"), 1)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (cat != VaultCategory.TXT) marginEnd = dp(6)
                }
                setOnClickListener {
                    currentCat = cat
                    prefsStore.saveLastCategory(cat.key)
                    render()
                }
            })
        }
        bodyContainer.addView(catRow)

        val search = EditText(this).apply {
            hint = "Cari nama file / belanjaan / link..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setText(searchQuery)
            textSize = 12.5f
            singleLine = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundBg(Color.parseColor("#1E293B"), 10, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val rowsWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                renderFileRows(rowsWrap)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        bodyContainer.addView(search)
        bodyContainer.addView(rowsWrap)
        renderFileRows(rowsWrap)
    }

    private fun renderFileRows(wrap: LinearLayout) {
        wrap.removeAllViews()
        val q = searchQuery.trim().lowercase()
        val items = store.listItems().filter {
            val catOk = (currentCat == VaultCategory.PIN && it.pinned) || it.category == currentCat
            if (q.isNotEmpty()) it.title.lowercase().contains(q) else catOk
        }
        if (items.isEmpty()) {
            wrap.addView(TextView(this).apply {
                text = "Kosong. Klik + Tambah di pojok kanan atas untuk menyimpan file TXT, daftar belanja, atau link."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(28), dp(16), dp(28))
            })
            return
        }
        items.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(11), dp(10), dp(11))
                background = roundBg(Color.parseColor("#1E293B"), 12, Color.parseColor("#334155"), 1)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { selectedItem = item; render() }
            }
            val icon = if (item.type == ItemType.CHECKLIST) "☑" else item.category.icon
            left.addView(TextView(this).apply {
                text = "$icon ${if (item.pinned) "★ " else ""}${item.title}"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            val sub = if (item.type == ItemType.CHECKLIST) {
                val ls = store.parseChecklist(store.readContent(item.id)).filterNot { it.isHeader }
                "${ls.count { it.checked }}/${ls.size} selesai · ${store.formatDate(item.updatedAt)}"
            } else {
                "${item.category.shortLabel} · ${store.formatSize(item.sizeBytes)} · ${store.formatDate(item.updatedAt)}"
            }
            left.addView(TextView(this).apply {
                text = sub
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
            })
            card.addView(left)
            if (item.type == ItemType.TEXT) {
                card.addView(makeBtn("COPY", "#2563EB") { store.copySafe(item.title, store.readContent(item.id)) })
            } else {
                card.addView(makeBtn("BUKA", "#0D9488") { selectedItem = item; render() })
            }
            wrap.addView(card)
        }
    }

    private fun renderChecklistScreen(item: VaultItem) {
        val lines = store.parseChecklist(store.readContent(item.id))
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        bar.addView(makeBtn("← Kembali", "#334155") { selectedItem = null; render() })
        bar.addView(spaceW(6))
        bar.addView(makeBtn("Copy Sisa", "#2563EB") {
            val rest = store.formatUncheckedOnly(lines)
            if (rest.isBlank()) Toast.makeText(this, "Semua sudah diceklis!", Toast.LENGTH_SHORT).show()
            else store.copySafe("Sisa ${item.title}", rest)
        })
        bar.addView(spaceW(6))
        bar.addView(makeBtn("Reset", "#D97706") {
            store.updateContent(item.id, store.serializeChecklist(lines.map { if (it.isHeader) it else it.copy(checked = false) }))
            render()
        })
        bar.addView(spaceW(6))
        bar.addView(makeBtn(if (item.pinned) "Unpin" else "Pin", "#475569") {
            selectedItem = item.copy(pinned = store.togglePin(item.id)); render()
        })
        bodyContainer.addView(bar)

        bodyContainer.addView(TextView(this).apply {
            text = "☑ ${item.title}"
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        })

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val et = EditText(this).apply {
            hint = "Tambah item (# Judul untuk grup)"
            setHintTextColor(Color.parseColor("#64748B")); setTextColor(Color.WHITE); textSize = 12.5f; singleLine = true
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundBg(Color.parseColor("#1E293B"), 8, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        addRow.addView(et)
        addRow.addView(spaceW(6))
        addRow.addView(makeBtn("+ Tambah", "#16A34A") {
            val t = et.text.toString().trim()
            if (t.isNotEmpty()) {
                lines.add(if (t.startsWith("#")) ChecklistLine(true, t.removePrefix("#").trim()) else ChecklistLine(false, t))
                store.updateContent(item.id, store.serializeChecklist(lines))
                render()
            }
        })
        bodyContainer.addView(addRow)

        lines.forEachIndexed { idx, ln ->
            if (ln.isHeader) {
                bodyContainer.addView(TextView(this).apply {
                    text = ln.text
                    setTextColor(Color.parseColor("#38BDF8"))
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(4), dp(10), dp(4), dp(3))
                })
            } else {
                val cb = CheckBox(this).apply {
                    text = ln.text
                    isChecked = ln.checked
                    textSize = 13.5f
                    setTextColor(if (ln.checked) Color.parseColor("#64748B") else Color.WHITE)
                    paintFlags = if (ln.checked) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                    setOnCheckedChangeListener { _, chk ->
                        lines[idx] = ln.copy(checked = chk)
                        setTextColor(if (chk) Color.parseColor("#64748B") else Color.WHITE)
                        paintFlags = if (chk) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                        store.updateContent(item.id, store.serializeChecklist(lines))
                    }
                }
                bodyContainer.addView(cb)
            }
        }

        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        foot.addView(makeBtn("Paste Daftar Baru", "#4F46E5") {
            val clip = store.getClipboardText()
            if (clip.isBlank()) Toast.makeText(this, "Clipboard kosong!", Toast.LENGTH_SHORT).show()
            else {
                lines.addAll(store.parseRawShoppingText(clip))
                store.updateContent(item.id, store.serializeChecklist(lines))
                render()
            }
        })
        foot.addView(spaceW(6))
        foot.addView(makeBtn("Export .txt", "#0D9488") { store.exportAndShare(item) })
        foot.addView(spaceW(6))
        foot.addView(makeBtn("Hapus", "#DC2626") { confirmDelete(item) })
        bodyContainer.addView(foot)
    }

    private fun renderTextScreen(item: VaultItem) {
        val content = store.readContent(item.id)
        val totalLines = content.lines().size

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        bar.addView(makeBtn("← Kembali", "#334155") { selectedItem = null; render() })
        bar.addView(spaceW(6))
        bar.addView(makeBtn("COPY", "#2563EB") { store.copySafe(item.title, content) })
        bar.addView(spaceW(6))
        bar.addView(makeBtn("EXPORT", "#0D9488") { store.exportAndShare(item) })
        bar.addView(spaceW(6))
        bar.addView(makeBtn(if (item.pinned) "Unpin" else "Pin", "#475569") {
            selectedItem = item.copy(pinned = store.togglePin(item.id)); render()
        })
        bodyContainer.addView(bar)

        bodyContainer.addView(TextView(this).apply {
            text = "${item.category.icon} ${item.title}"
            setTextColor(Color.WHITE); textSize = 16f; setTypeface(null, Typeface.BOLD)
        })
        bodyContainer.addView(TextView(this).apply {
            text = "${store.formatSize(item.sizeBytes)} · $totalLines baris · ${store.formatDate(item.updatedAt)}"
            setTextColor(Color.parseColor("#94A3B8")); textSize = 11.5f
            setPadding(0, dp(2), 0, dp(8))
        })

        val rangeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        val etFrom = EditText(this).apply {
            hint = "1"; inputType = InputType.TYPE_CLASS_NUMBER; setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f; setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundBg(Color.parseColor("#1E293B"), 6, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(60), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val etTo = EditText(this).apply {
            hint = "$totalLines"; inputType = InputType.TYPE_CLASS_NUMBER; setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f; setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundBg(Color.parseColor("#1E293B"), 6, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rangeRow.addView(TextView(this).apply { text = "Copy Baris "; setTextColor(Color.parseColor("#CBD5E1")); textSize = 12f })
        rangeRow.addView(etFrom)
        rangeRow.addView(TextView(this).apply { text = " s/d "; setTextColor(Color.parseColor("#CBD5E1")); textSize = 12f })
        rangeRow.addView(etTo)
        rangeRow.addView(spaceW(6))
        rangeRow.addView(makeBtn("Salin", "#4F46E5") {
            val all = content.lines()
            val f = (etFrom.text.toString().toIntOrNull() ?: 1).coerceIn(1, maxOf(1, all.size))
            val t = (etTo.text.toString().toIntOrNull() ?: all.size).coerceIn(f, maxOf(f, all.size))
            store.copySafe("${item.title} ($f-$t)", all.subList(f - 1, t).joinToString("\n"))
        })
        bodyContainer.addView(rangeRow)

        val preview = if (content.length > 35000) {
            content.take(35000) + "\n\n... (preview dipotong di 35.000 karakter · file asli UTUH ${store.formatSize(item.sizeBytes)})"
        } else content

        bodyContainer.addView(TextView(this).apply {
            text = preview
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = roundBg(Color.parseColor("#020617"), 10, Color.parseColor("#334155"), 1)
        })

        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        foot.addView(makeBtn("+ Append Clipboard", "#16A34A") {
            val clip = store.getClipboardText()
            if (clip.isBlank()) Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show()
            else {
                val sz = store.appendContent(item.id, clip)
                selectedItem = item.copy(sizeBytes = sz)
                Toast.makeText(this, "Ditambahkan (${store.formatSize(sz)})", Toast.LENGTH_SHORT).show()
                render()
            }
        })
        foot.addView(spaceW(6))
        foot.addView(makeBtn("Hapus", "#DC2626") { confirmDelete(item) })
        bodyContainer.addView(foot)
    }

    private fun renderFloatingTab() {
        val prefs = prefsStore.load()
        val running = FloatingVaultService.isRunning

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundBg(Color.parseColor("#1E293B"), 14, Color.parseColor("#334155"), 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        card.addView(TextView(this).apply {
            text = "Kontrol Floating Overlay"
            setTextColor(Color.WHITE); textSize = 15f; setTypeface(null, Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity))
                "Izin 'Tampilkan di atas aplikasi lain' belum aktif."
            else if (running) "Floating aktif! Ketuk bubble QV di layar."
            else "Izin siap. Klik Nyalakan untuk memunculkan bubble QV."
            setTextColor(Color.parseColor("#94A3B8")); textSize = 12f
            setPadding(0, dp(4), 0, dp(10))
        })
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(makeBtn(if (running) "Matikan Floating" else "Nyalakan Floating", if (running) "#DC2626" else "#2563EB") {
            if (running) stopFloating() else startFloating()
        })
        btnRow.addView(spaceW(8))
        btnRow.addView(makeBtn("Izin Overlay", "#334155") { openOverlayPermission() })
        card.addView(btnRow)
        bodyContainer.addView(card)

        val styleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundBg(Color.parseColor("#1E293B"), 14, Color.parseColor("#334155"), 1)
        }
        styleCard.addView(TextView(this).apply {
            text = "Tampilan Bubble & Panel"
            setTextColor(Color.WHITE); textSize = 15f; setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })

        val lblSize = TextView(this).apply {
            text = "Ukuran Bubble: ${prefs.bubbleSizeDp} dp"
            setTextColor(Color.parseColor("#CBD5E1")); textSize = 12.5f
        }
        val sbSize = SeekBar(this).apply {
            max = 32; progress = prefs.bubbleSizeDp - 40
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 40 + p
                    lblSize.text = "Ukuran Bubble: $v dp"
                    prefsStore.save(prefsStore.load().copy(bubbleSizeDp = v))
                    refreshFloatingStyle()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        styleCard.addView(lblSize); styleCard.addView(sbSize)

        val lblAlpha = TextView(this).apply {
            text = "Transparansi Bubble: ${prefs.bubbleAlphaPct}%"
            setTextColor(Color.parseColor("#CBD5E1")); textSize = 12.5f
            setPadding(0, dp(10), 0, 0)
        }
        val sbAlpha = SeekBar(this).apply {
            max = 65; progress = prefs.bubbleAlphaPct - 35
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 35 + p
                    lblAlpha.text = "Transparansi Bubble: $v%"
                    prefsStore.save(prefsStore.load().copy(bubbleAlphaPct = v))
                    refreshFloatingStyle()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        styleCard.addView(lblAlpha); styleCard.addView(sbAlpha)

        val lblPanel = TextView(this).apply {
            text = "Transparansi Panel: ${prefs.panelAlphaPct}%"
            setTextColor(Color.parseColor("#CBD5E1")); textSize = 12.5f
            setPadding(0, dp(10), 0, 0)
        }
        val sbPanel = SeekBar(this).apply {
            max = 40; progress = prefs.panelAlphaPct - 60
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 60 + p
                    lblPanel.text = "Transparansi Panel: $v%"
                    prefsStore.save(prefsStore.load().copy(panelAlphaPct = v))
                    refreshFloatingStyle()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        styleCard.addView(lblPanel); styleCard.addView(sbPanel)

        styleCard.addView(TextView(this).apply {
            text = "Warna Bubble"
            setTextColor(Color.parseColor("#CBD5E1")); textSize = 12.5f
            setPadding(0, dp(12), 0, dp(6))
        })
        val colors = listOf("#2563EB" to "Biru", "#16A34A" to "Hijau", "#0D9488" to "Teal", "#7C3AED" to "Ungu", "#334155" to "Slate")
        val cRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        colors.forEach { (hex, label) ->
            cRow.addView(TextView(this).apply {
                text = label
                textSize = 10.5f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setTypeface(null, Typeface.BOLD)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                background = roundBg(Color.parseColor(hex), 8)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
                setOnClickListener {
                    prefsStore.save(prefsStore.load().copy(bubbleColorHex = hex))
                    refreshFloatingStyle()
                    Toast.makeText(this@MainActivity, "Warna: $label", Toast.LENGTH_SHORT).show()
                }
            })
        }
        styleCard.addView(cRow)
        bodyContainer.addView(styleCard)
    }

    private fun showAddDialog(prefillTitle: String = "", prefillContent: String = "") {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        val etTitle = EditText(this).apply {
            hint = "Judul (mis: Belanja Senin / URL exec)"
            setText(prefillTitle)
        }
        var chosenCat = if (currentCat == VaultCategory.PIN) VaultCategory.TXT else currentCat
        val catLabels = arrayOf("Belanja / Checklist", "Link & Token", "Kode & File TXT")
        val catValues = arrayOf(VaultCategory.BELANJA, VaultCategory.LINK, VaultCategory.TXT)
        val catBtn = Button(this).apply {
            text = "Folder: ${chosenCat.label}"
            isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Pilih Folder")
                    .setItems(catLabels) { _, which ->
                        chosenCat = catValues[which]
                        text = "Folder: ${chosenCat.label}"
                    }.show()
            }
        }
        val etContent = EditText(this).apply {
            hint = "Paste teks panjang, link, token, atau daftar belanja..."
            minLines = 5
            gravity = Gravity.TOP
            setText(prefillContent)
        }
        wrap.addView(etTitle)
        wrap.addView(catBtn)
        wrap.addView(etContent)

        AlertDialog.Builder(this)
            .setTitle("Simpan ke QuickVault")
            .setView(wrap)
            .setNeutralButton("Paste") { _, _ ->
                showAddDialog(etTitle.text.toString(), store.getClipboardText())
            }
            .setPositiveButton("Simpan") { _, _ ->
                val txt = etContent.text.toString()
                if (txt.isBlank()) {
                    Toast.makeText(this, "Isi belum boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val item = store.createItem(
                    title = etTitle.text.toString(),
                    category = chosenCat,
                    type = if (chosenCat == VaultCategory.BELANJA) ItemType.CHECKLIST else ItemType.TEXT,
                    content = txt,
                    pinned = currentCat == VaultCategory.PIN
                )
                activeTab = "FILES"
                currentCat = item.category
                selectedItem = item
                render()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmDelete(item: VaultItem) {
        AlertDialog.Builder(this)
            .setTitle("Hapus '${item.title}'?")
            .setMessage("File ini akan dihapus permanen dari QuickVault.")
            .setPositiveButton("Hapus") { _, _ ->
                store.deleteItem(item.id)
                selectedItem = null
                render()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun startFloating() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            openOverlayPermission()
            Toast.makeText(this, "Aktifkan izin 'Tampilkan di atas aplikasi lain' dulu.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(this, FloatingVaultService::class.java).apply { action = FloatingVaultService.ACTION_START }
        ContextCompat.startForegroundService(this, intent)
        bodyContainer.postDelayed({ render() }, 350)
    }

    private fun stopFloating() {
        val intent = Intent(this, FloatingVaultService::class.java).apply { action = FloatingVaultService.ACTION_STOP }
        startService(intent)
        bodyContainer.postDelayed({ render() }, 350)
    }

    private fun refreshFloatingStyle() {
        if (!FloatingVaultService.isRunning) return
        startService(Intent(this, FloatingVaultService::class.java).apply { action = FloatingVaultService.ACTION_REFRESH_STYLE })
    }

    private fun openOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun makeBtn(label: String, hex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(11), dp(7), dp(11), dp(7))
            background = roundBg(Color.parseColor(hex), 8)
            setOnClickListener { onClick() }
        }
    }

    private fun spaceW(dpVal: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(dpVal), 1)
    }
}
