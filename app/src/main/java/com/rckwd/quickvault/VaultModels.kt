package com.rckwd.quickvault

enum class VaultCategory(val key: String, val label: String, val shortLabel: String, val icon: String) {
    PIN("PIN", "Akses Cepat (Pin)", "Pin", "★"),
    BELANJA("BELANJA", "Belanja / Checklist", "Belanja", "☑"),
    LINK("LINK", "Link & Token", "Link", "🔗"),
    TXT("TXT", "Kode & File TXT", "TXT", "📄");

    companion object {
        fun fromKey(k: String?): VaultCategory {
            return values().firstOrNull { it.key.equals(k, ignoreCase = true) } ?: TXT
        }
    }
}

enum class ItemType(val key: String) {
    TEXT("TEXT"),
    CHECKLIST("CHECKLIST");

    companion object {
        fun fromKey(k: String?): ItemType {
            return if (k.equals("CHECKLIST", ignoreCase = true)) CHECKLIST else TEXT
        }
    }
}

data class VaultItem(
    val id: String,
    val title: String,
    val category: VaultCategory,
    val type: ItemType,
    val pinned: Boolean = false,
    val sizeBytes: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val ext: String = "txt"
)

data class ChecklistLine(
    val isHeader: Boolean,
    val text: String,
    val checked: Boolean = false
)
