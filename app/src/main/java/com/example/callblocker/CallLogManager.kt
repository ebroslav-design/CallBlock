package com.example.callblocker

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class CallLogItem(
    val id: String,
    val phoneNumber: String,
    val contactName: String?,
    val timestampMillis: Long,
    val isBlocked: Boolean,
    val simSlot: Int
) {
    val number: String
        get() = phoneNumber

    val name: String
        get() = contactName.orEmpty()
}

object CallLogManager {

    private const val PREFS_NAME = "callblocker_call_log_v1"
    private const val KEY_LOGS = "call_logs"
    private const val MAX_ITEMS = 200

    fun recordCall(
        context: Context,
        phoneNumber: String,
        fallbackName: String = "",
        isBlocked: Boolean,
        simSlot: Int = 0,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        val cleanNumber = phoneNumber.trim()
        val displayNumber = if (cleanNumber.isEmpty()) "Скрытый номер" else cleanNumber
        val resolvedName = resolveContactName(context, cleanNumber)
            ?: fallbackName.trim().takeIf { it.isNotEmpty() }

        val current = getLogs(context).toMutableList()
        current.add(
            0,
            CallLogItem(
                id = UUID.randomUUID().toString(),
                phoneNumber = displayNumber,
                contactName = resolvedName,
                timestampMillis = timestampMillis,
                isBlocked = isBlocked,
                simSlot = simSlot
            )
        )
        if (current.size > MAX_ITEMS) {
            current.subList(MAX_ITEMS, current.size).clear()
        }
        saveLogs(context, current)
    }

    fun getLogs(context: Context): List<CallLogItem> {
        val raw = prefs(context).getString(KEY_LOGS, "[]") ?: "[]"
        val result = mutableListOf<CallLogItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("contactName", "")
                result.add(
                    CallLogItem(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        phoneNumber = obj.optString("phoneNumber", ""),
                        contactName = name.ifBlank { null },
                        timestampMillis = obj.optLong("timestampMillis", 0L),
                        isBlocked = obj.optBoolean("isBlocked", false),
                        simSlot = obj.optInt("simSlot", 0)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun getCalls(context: Context): List<CallLogItem> = getLogs(context)

    private fun resolveContactName(context: Context, phoneNumber: String): String? {
        val trimmed = phoneNumber.trim()
        if (trimmed.isEmpty() || trimmed == "Скрытый номер") return null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(trimmed)
        )
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun saveLogs(context: Context, logs: List<CallLogItem>) {
        val arr = JSONArray()
        for (item in logs) {
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("phoneNumber", item.phoneNumber)
                put("contactName", item.contactName ?: "")
                put("timestampMillis", item.timestampMillis)
                put("isBlocked", item.isBlocked)
                put("simSlot", item.simSlot)
            })
        }
        prefs(context).edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
