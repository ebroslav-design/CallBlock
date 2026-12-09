package com.example.callblocker

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.SubscriptionManager

class CallBlockerScreeningService : CallScreeningService() {

    override fun onCreate() {
        super.onCreate()
        AppLogger.init(this)
    }

    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(callDetails, CallResponse.Builder().setDisallowCall(false).build())
            return
        }

        val number = extractNumber(callDetails.handle)
        val displayName = callDetails.callerDisplayName ?: callDetails.contactDisplayName ?: ""
        val simSlot = getSimSlot(callDetails)
        val isPremium = RulesManager.isPremium(applicationContext)
        val inContacts = isInContacts(applicationContext, number)

        val shouldBlock = shouldBlockCall(applicationContext, number, displayName, simSlot)
        
        CallLogManager.recordCall(
            context = applicationContext,
            phoneNumber = number,
            fallbackName = displayName,
            isBlocked = shouldBlock,
            simSlot = simSlot
        )

        val logLine = "Incoming: number='$number', name='$displayName', sim=$simSlot, premium=$isPremium, inContacts=$inContacts -> block=$shouldBlock"
        AppLogger.d("Screening", logLine)

        val response = CallResponse.Builder()
            .setDisallowCall(shouldBlock)
            .setRejectCall(shouldBlock)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        respondToCall(callDetails, response)
    }

    private fun shouldBlockCall(
        context: Context,
        number: String,
        displayName: String,
        simSlot: Int
    ): Boolean {
        val mode = RulesManager.getSimMode(context, if (simSlot > 0) simSlot else 1) // Если 0, применяем SIM 1 (или можно брать обе)

        if (mode == SimBlockMode.OFF) return false

        val inContacts = isInContacts(context, number)
        
        // Если блокируем ВСЕХ неизвестных, а номер в контактах - пропускаем
        if (mode == SimBlockMode.ALL_UNKNOWN && inContacts) {
            return false
        }

        val isPremium = RulesManager.isPremium(context)
        val rules = RulesManager.getRules(context)

        if (isPremium) {
            if (rules.any { it.type == "number" && matchesSim(it.sim, simSlot) && matchesExactNumber(number, it.value) }) {
                return true
            }
            val regionCode = extractRegionCode(number)
            if (regionCode.isNotEmpty() && rules.any { it.type == "region" && matchesSim(it.sim, simSlot) && cleanDigits(it.value) == regionCode }) {
                return true
            }
            if (displayName.isNotBlank() && rules.any { it.type == "keyword" && matchesSim(it.sim, simSlot) && displayName.contains(it.value.trim(), ignoreCase = true) }) {
                return true
            }
        }

        // Если блокируем всех неизвестных (и это не контакт)
        if (mode == SimBlockMode.ALL_UNKNOWN && !inContacts) {
            return true
        }

        return false
    }

    private fun matchesSim(ruleSim: Int, currentSim: Int): Boolean =
        ruleSim == 0 || currentSim == 0 || ruleSim == currentSim

    private fun matchesExactNumber(a: String, b: String): Boolean {
        val ca = normalizePhone(a)
        val cb = normalizePhone(b)
        if (ca.isEmpty() || cb.isEmpty()) return false
        return ca == cb || ca.endsWith(cb) || cb.endsWith(ca)
    }

    private fun extractRegionCode(rawNumber: String): String {
        val normalized = normalizePhone(rawNumber)
        return if (normalized.length == 11 && normalized.startsWith("7")) {
            normalized.substring(1, 4)
        } else if (normalized.length == 10) {
            normalized.substring(0, 3)
        } else {
            ""
        }
    }

    private fun normalizePhone(num: String): String {
        val digits = cleanDigits(num)
        return if (digits.length == 11 && digits.startsWith("8")) "7" + digits.substring(1) else digits
    }

    private fun cleanDigits(num: String): String = num.replace(Regex("[^0-9]"), "")

    private fun extractNumber(handle: Uri?): String {
        if (handle == null) return ""
        return if (handle.scheme == "tel") handle.schemeSpecificPart ?: "" else ""
    }

    private fun isInContacts(context: Context, number: String): Boolean {
        if (number.isBlank()) return false
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun getSimSlot(callDetails: Call.Details): Int {
        return try {
            val account = callDetails.accountHandle ?: return 0
            val subManager = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val subs = subManager.activeSubscriptionInfoList ?: return 0
            val id = account.id
            val match = subs.find { it.iccId == id || it.subscriptionId.toString() == id || id.contains(it.subscriptionId.toString()) }
            match?.simSlotIndex?.plus(1) ?: 0
        } catch (_: Exception) {
            0
        }
    }
}
