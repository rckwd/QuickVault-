package com.rckwd.quickvault

import android.content.Context

data class VaultPrefs(
    val bubbleSizeDp: Int = 52,       // 40..72
    val bubbleAlphaPct: Int = 90,     // 35..100
    val bubbleColorHex: String = "#2563EB",
    val panelAlphaPct: Int = 96,      // 60..100
    val lastCategory: String = VaultCategory.PIN.key
)

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("quickvault_prefs", Context.MODE_PRIVATE)

    fun load(): VaultPrefs = VaultPrefs(
        bubbleSizeDp = sp.getInt("bubble_size_dp", 52).coerceIn(40, 72),
        bubbleAlphaPct = sp.getInt("bubble_alpha_pct", 90).coerceIn(35, 100),
        bubbleColorHex = sp.getString("bubble_color", "#2563EB") ?: "#2563EB",
        panelAlphaPct = sp.getInt("panel_alpha_pct", 96).coerceIn(60, 100),
        lastCategory = sp.getString("last_category", VaultCategory.PIN.key) ?: VaultCategory.PIN.key
    )

    fun save(p: VaultPrefs) {
        sp.edit()
            .putInt("bubble_size_dp", p.bubbleSizeDp.coerceIn(40, 72))
            .putInt("bubble_alpha_pct", p.bubbleAlphaPct.coerceIn(35, 100))
            .putString("bubble_color", p.bubbleColorHex)
            .putInt("panel_alpha_pct", p.panelAlphaPct.coerceIn(60, 100))
            .putString("last_category", p.lastCategory)
            .apply()
    }

    fun saveLastCategory(key: String) {
        sp.edit().putString("last_category", key).apply()
    }
}
