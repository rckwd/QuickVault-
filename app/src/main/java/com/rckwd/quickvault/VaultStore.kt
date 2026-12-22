package com.rckwd.quickvault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class VaultStore(private val context: Context) {
    private val rootDir = File(context.filesDir, "vault").apply { mkdirs() }
    private val itemsDir = File(rootDir, "items").apply { mkdirs() }
    private val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
    private val indexFile = File(rootDir, "vault_index.json")

    companion object {
        const val SAFE_CLIPBOARD_BYTES = 750_000 // Safe below Android ~1MB Binder limit
    }

    @Synchronized
    fun listItems(): List<VaultItem> {
        ensureSeeded()
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            val out = mutableListOf<VaultItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    VaultItem(
                        id = o.optString("id"),
                        title = o.optString("title", "Tanpa Judul"),
                        category = VaultCategory.fromKey(o.optString("category")),
                        type = ItemType.fromKey(o.optString("type")),
                        pinned = o.optBoolean("pinned", false),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        ext = o.optString("ext", "txt").ifBlank { "txt" }
                    )
                )
            }
            out.sortedWith(compareByDescending<VaultItem> { it.pinned }.thenByDescending { it.updatedAt })
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    private fun saveIndex(items: List<VaultItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("category", it.category.key)
                    .put("type", it.type.key)
                    .put("pinned", it.pinned)
                    .put("sizeBytes", it.sizeBytes)
                    .put("updatedAt", it.updatedAt)
                    .put("ext", it.ext)
            )
        }
        indexFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun contentFile(id: String): File = File(itemsDir, "$id.txt")

    fun readContent(id: String): String {
        val f = contentFile(id)
        return if (f.exists()) f.readText(Charsets.UTF_8) else ""
    }

    @Synchronized
    fun createItem(
        title: String,
        category: VaultCategory,
        type: ItemType,
        content: String,
        pinned: Boolean = false,
        ext: String = "txt"
    ): VaultItem {
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val cleanContent = if (type == ItemType.CHECKLIST && !looksStructuredChecklist(content)) {
            serializeChecklist(parseRawShoppingText(content))
        } else {
            content
        }
        val f = contentFile(id)
        f.writeText(cleanContent, Charsets.UTF_8)
        val item = VaultItem(
            id = id,
            title = title.trim().ifBlank { if (type == ItemType.CHECKLIST) "Daftar Belanja" else "Catatan Baru" },
            category = category,
            type = type,
            pinned = pinned,
            sizeBytes = f.length(),
            updatedAt = System.currentTimeMillis(),
            ext = ext.trim().lowercase(Locale.ROOT).replace(".", "").ifBlank { "txt" }
        )
        val list = listItems().toMutableList()
        list.add(0, item)
        saveIndex(list)
        return item
    }

    @Synchronized
    fun updateContent(id: String, newContent: String, newTitle: String? = null) {
        val f = contentFile(id)
        f.writeText(newContent, Charsets.UTF_8)
        val list = listItems().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val old = list[idx]
            list[idx] = old.copy(
                title = newTitle?.trim()?.takeIf { it.isNotEmpty() } ?: old.title,
                sizeBytes = f.length(),
                updatedAt = System.currentTimeMillis()
            )
            saveIndex(list)
        }
    }

    @Synchronized
    fun appendContent(id: String, extraText: String): Long {
        val f = contentFile(id)
        val current = if (f.exists()) f.readText(Charsets.UTF_8) else ""
        val sep = if (current.isNotEmpty() && !current.endsWith("\n")) "\n" else ""
        f.appendText(sep + extraText, Charsets.UTF_8)
        val newSize = f.length()
        val list = listItems().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            list[idx] = list[idx].copy(sizeBytes = newSize, updatedAt = System.currentTimeMillis())
            saveIndex(list)
        }
        return newSize
    }

    @Synchronized
    fun togglePin(id: String): Boolean {
        val list = listItems().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val newPin = !list[idx].pinned
        list[idx] = list[idx].copy(pinned = newPin)
        saveIndex(list)
        return newPin
    }

    @Synchronized
    fun deleteItem(id: String) {
        val f = contentFile(id)
        if (f.exists()) f.delete()
        val list = listItems().filterNot { it.id == id }
        saveIndex(list)
    }

    // ---- Checklist helpers ----
    private fun looksStructuredChecklist(raw: String): Boolean {
        return raw.lines().any {
            val t = it.trim()
            t.startsWith("[ ] ") || t.startsWith("[x] ") || t.startsWith("[X] ") || t.startsWith("# ")
        }
    }

    fun parseRawShoppingText(raw: String): List<ChecklistLine> {
        val blocks = raw.replace("\r\n", "\n").split(Regex("\n\\s*\n"))
        val out = mutableListOf<ChecklistLine>()
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines.size == 1) {
                val l = lines[0]
                if (l.startsWith("# ")) {
                    out.add(ChecklistLine(isHeader = true, text = l.removePrefix("# ").trim()))
                } else {
                    out.add(ChecklistLine(isHeader = false, text = stripCheckbox(l), checked = isCheckedPrefix(l)))
                }
            } else {
                // First line in multi-line block without leading digit acts as group header (e.g. "Jepit 165 cewek")
                lines.forEachIndexed { idx, l ->
                    if (l.startsWith("# ")) {
                        out.add(ChecklistLine(isHeader = true, text = l.removePrefix("# ").trim()))
                    } else if (idx == 0 && !l.startsWith("[") && !l.first().isDigit()) {
                        out.add(ChecklistLine(isHeader = true, text = l))
                    } else {
                        out.add(ChecklistLine(isHeader = false, text = stripCheckbox(l), checked = isCheckedPrefix(l)))
                    }
                }
            }
        }
        return out
    }

    private fun isCheckedPrefix(line: String): Boolean =
        line.startsWith("[x] ", true) || line.startsWith("☑") || line.startsWith("✓")

    private fun stripCheckbox(line: String): String =
        line.replace(Regex("^(\\[[ xX]\\]|☐|☑|✓|-|\\*)\\s*"), "").trim()

    fun parseChecklist(stored: String): MutableList<ChecklistLine> {
        val out = mutableListOf<ChecklistLine>()
        stored.replace("\r\n", "\n").lines().forEach { line ->
            val t = line.trim()
            if (t.isEmpty()) return@forEach
            when {
                t.startsWith("# ") -> out.add(ChecklistLine(isHeader = true, text = t.removePrefix("# ").trim()))
                t.startsWith("[x] ", true) -> out.add(ChecklistLine(isHeader = false, text = t.substring(4).trim(), checked = true))
                t.startsWith("[ ] ") -> out.add(ChecklistLine(isHeader = false, text = t.substring(4).trim(), checked = false))
                else -> out.add(ChecklistLine(isHeader = false, text = t, checked = false))
            }
        }
        return out
    }

    fun serializeChecklist(lines: List<ChecklistLine>): String {
        return lines.joinToString("\n") {
            when {
                it.isHeader -> "# ${it.text}"
                it.checked -> "[x] ${it.text}"
                else -> "[ ] ${it.text}"
            }
        }
    }

    fun formatUncheckedOnly(lines: List<ChecklistLine>): String {
        val out = mutableListOf<String>()
        var pendingHeader: String? = null
        for (l in lines) {
            if (l.isHeader) {
                pendingHeader = l.text
            } else if (!l.checked) {
                if (pendingHeader != null) {
                    if (out.isNotEmpty()) out.add("")
                    out.add(pendingHeader)
                    pendingHeader = null
                }
                out.add("- ${l.text}")
            }
        }
        return out.joinToString("\n")
    }

    fun copySafe(label: String, text: String): Boolean {
        val bytes = text.toByteArray(Charsets.UTF_8).size
        if (bytes > SAFE_CLIPBOARD_BYTES) {
            Toast.makeText(
                context,
                "Teks terlalu besar (${formatSize(bytes.toLong())}). Gunakan 'Copy Baris X-Y' atau 'Export .txt'.",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Disalin: $label", Toast.LENGTH_SHORT).show()
        return true
    }

    fun getClipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    }

    fun exportAndShare(item: VaultItem): Boolean {
        return try {
            val safeName = item.title.replace(Regex("[^a-zA-Z0-9._-]+"), "_").trim('_').ifBlank { "quickvault" }
            val outFile = File(exportDir, "$safeName.${item.ext}")
            val content = if (item.type == ItemType.CHECKLIST) {
                parseChecklist(readContent(item.id)).joinToString("\n") {
                    when {
                        it.isHeader -> "\n[${it.text}]"
                        it.checked -> "[x] ${it.text}"
                        else -> "[ ] ${it.text}"
                    }
                }.trim()
            } else {
                readContent(item.id)
            }
            outFile.writeText(content, Charsets.UTF_8)
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, item.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Kirim / Simpan ${outFile.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (e: Exception) {
            Toast.makeText(context, "Gagal export: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun ensureSeeded() {
        if (indexFile.exists()) return
        val sampleShop = """
            # Jepit 165 cewek
            [ ] 30-31 pink
            [ ] 30-31 fuschia
            # 165 cowok
            [ ] 24-25 hitam
            # 069 roblox
            [ ] 34-35 abu
            # new roblox
            [ ] 26-27 hitam
            [ ] 34-35 hitam 3
            [ ] 34-35 abu 3
            [ ] 32-33 navy 3
        """.trimIndent()
        val f1 = contentFile("seed_belanja")
        f1.writeText(sampleShop, Charsets.UTF_8)
        val f2 = contentFile("seed_link")
        f2.writeText("https://script.google.com/macros/s/GANTI_URL_EXEC/exec", Charsets.UTF_8)
        val f3 = contentFile("seed_txt")
        f3.writeText("Simpan kodingan panjang atau file .txt di sini.\nAman tanpa batas clipboard Android.\nBisa Copy Baris X-Y, Append, atau Share sebagai .txt.", Charsets.UTF_8)

        val now = System.currentTimeMillis()
        saveIndex(
            listOf(
                VaultItem("seed_belanja", "Belanja Sandal (Contoh)", VaultCategory.BELANJA, ItemType.CHECKLIST, true, f1.length(), now, "txt"),
                VaultItem("seed_link", "Link /exec Apps Script", VaultCategory.LINK, ItemType.TEXT, true, f2.length(), now - 1000, "txt"),
                VaultItem("seed_txt", "Catatan Kode Panjang", VaultCategory.TXT, ItemType.TEXT, false, f3.length(), now - 2000, "txt")
            )
        )
    }

    fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun formatDate(ms: Long): String {
        if (ms <= 0L) return "-"
        return SimpleDateFormat("dd MMM · HH:mm", Locale("id", "ID")).format(Date(ms))
    }
}
