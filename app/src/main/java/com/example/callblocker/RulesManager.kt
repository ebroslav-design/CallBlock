package com.example.callblocker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class SimBlockMode {
    OFF,          // Не блокировать
    FILTER_ONLY,  // Блокировать только по фильтру
    ALL_UNKNOWN   // Блокировать всех, кроме контактов
}

object RulesManager {

    private const val PREFS_NAME = "callblocker_prefs_v2"
    private const val KEY_RULES = "block_rules"
    private const val KEY_BLOCK_UNKNOWN = "block_unknown" // для Free
    private const val KEY_SIM1_MODE = "sim1_mode"         // для Premium
    private const val KEY_SIM2_MODE = "sim2_mode"         // для Premium
    private const val KEY_RECORDING = "recording_enabled"
    private const val KEY_PREMIUM_PURCHASED = "premium_purchased"

    fun isPremium(context: Context): Boolean =
        BuildConfig.IS_PREMIUM_FLAVOR || prefs(context).getBoolean(KEY_PREMIUM_PURCHASED, false)

    fun setPremiumPurchased(context: Context, purchased: Boolean) {
        prefs(context).edit().putBoolean(KEY_PREMIUM_PURCHASED, purchased).apply()
        if (!purchased) {
            setSimMode(context, 1, SimBlockMode.OFF)
            setSimMode(context, 2, SimBlockMode.OFF)
        }
    }

    // --- ЛОГИКА ДЛЯ FREE ---
    fun isBlockUnknownEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BLOCK_UNKNOWN, false)

    fun setBlockUnknownEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BLOCK_UNKNOWN, enabled).apply()
    }

    // --- ЛОГИКА ДЛЯ PREMIUM (SIM) ---
    fun getSimMode(context: Context, simSlot: Int): SimBlockMode {
        if (!isPremium(context)) {
            return if (isBlockUnknownEnabled(context)) SimBlockMode.ALL_UNKNOWN else SimBlockMode.OFF
        }
        val key = if (simSlot == 1) KEY_SIM1_MODE else KEY_SIM2_MODE
        val defaultMode = SimBlockMode.ALL_UNKNOWN.name
        val modeStr = prefs(context).getString(key, defaultMode) ?: defaultMode
        return try {
            SimBlockMode.valueOf(modeStr)
        } catch (_: Exception) {
            SimBlockMode.ALL_UNKNOWN
        }
    }

    fun setSimMode(context: Context, simSlot: Int, mode: SimBlockMode) {
        val key = if (simSlot == 1) KEY_SIM1_MODE else KEY_SIM2_MODE
        prefs(context).edit().putString(key, mode.name).apply()
    }

    fun getSimModeLabel(mode: SimBlockMode): String {
        return when (mode) {
            SimBlockMode.OFF -> "Не блокировать"
            SimBlockMode.FILTER_ONLY -> "Только по фильтру"
            SimBlockMode.ALL_UNKNOWN -> "Все неизвестные"
        }
    }

    // --- ЗАПИСЬ РАЗГОВОРОВ ---
    fun isRecordingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RECORDING, false)

    fun setRecordingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_RECORDING, enabled).apply()
    }

    // --- ПРАВИЛА ФИЛЬТРАЦИИ ---
    fun getRules(context: Context): List<BlockRule> {
        val raw = prefs(context).getString(KEY_RULES, "[]") ?: "[]"
        val list = mutableListOf<BlockRule>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    BlockRule(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        value = obj.getString("value"),
                        type = obj.getString("type"),
                        sim = obj.optInt("sim", 0)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun addRule(context: Context, value: String, type: String, sim: Int) {
        val current = getRules(context).toMutableList()
        val effectiveSim = if (isPremium(context)) sim else 0
        current.add(0, BlockRule(UUID.randomUUID().toString(), value, type, effectiveSim))
        saveRules(context, current)
    }

    fun removeRule(context: Context, rule: BlockRule) {
        val current = getRules(context).filterNot { it.id == rule.id }
        saveRules(context, current)
    }

    private fun saveRules(context: Context, rules: List<BlockRule>) {
        val arr = JSONArray()
        for (r in rules) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("value", r.value)
                put("type", r.type)
                put("sim", r.sim)
            })
        }
        prefs(context).edit().putString(KEY_RULES, arr.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
