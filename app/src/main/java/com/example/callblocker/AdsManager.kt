package com.example.callblocker

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.my.target.ads.InterstitialAd
import com.my.target.common.models.IAdLoadingError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AdsManager {

    private const val MYTARGET_SLOT_ID = 123456
    private const val PREFS_NAME = "callblocker_ads_prefs"
    private const val KEY_NO_AD_FALLBACK_DATE = "no_ad_fallback_date"
    private const val KEY_NO_AD_FALLBACK_COUNT = "no_ad_fallback_count"
    private const val MAX_DAILY_NO_AD_FALLBACKS = 1

    private var playsInCurrentSession = 0

    fun resetSession() {
        playsInCurrentSession = 0
        AppLogger.d("AdsManager", "Session play counter reset")
    }

    fun requestPlaybackWithAd(activity: Activity, onReadyToPlay: () -> Unit) {
        if (RulesManager.isPremium(activity)) {
            onReadyToPlay()
            return
        }

        val needAd = (playsInCurrentSession == 0) || (playsInCurrentSession % 15 == 0)
        playsInCurrentSession++

        if (!needAd) {
            onReadyToPlay()
            return
        }

        showInterstitial(
            activity = activity,
            onFinished = onReadyToPlay,
            onNoAdFallback = onReadyToPlay
        )
    }

    fun requestRecordingToggleWithAd(
        activity: Activity,
        onAllowed: () -> Unit,
        onBlocked: (String) -> Unit
    ) {
        if (RulesManager.isPremium(activity)) {
            onAllowed()
            return
        }

        if (!isNetworkAvailable(activity)) {
            onBlocked("Для включения записи в FREE-версии подключите интернет")
            return
        }

        showInterstitial(
            activity = activity,
            onFinished = onAllowed,
            onNoAdFallback = {
                if (consumeDailyNoAdFallback(activity)) {
                    onAllowed()
                } else {
                    onBlocked("Реклама недоступна. Повторите позже или оформите Premium")
                }
            }
        )
    }

    private fun showInterstitial(
        activity: Activity,
        onFinished: () -> Unit,
        onNoAdFallback: () -> Unit
    ) {
        try {
            val ad = InterstitialAd(MYTARGET_SLOT_ID, activity)
            ad.setListener(object : InterstitialAd.InterstitialAdListener {
                override fun onLoad(interstitialAd: InterstitialAd) {
                    interstitialAd.show()
                }

                override fun onNoAd(error: IAdLoadingError, ad: InterstitialAd) {
                    AppLogger.w("AdsManager", "No ad: ${error.code} ${error.message}")
                    onNoAdFallback()
                }

                override fun onClick(interstitialAd: InterstitialAd) {}
                override fun onDisplay(interstitialAd: InterstitialAd) {}
                override fun onDismiss(interstitialAd: InterstitialAd) {
                    onFinished()
                }
                override fun onVideoCompleted(interstitialAd: InterstitialAd) {}
            })
            ad.load()
        } catch (e: Exception) {
            AppLogger.e("AdsManager", "Ad load error", e)
            onNoAdFallback()
        }
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } else {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            info != null && info.isConnected
        }
    }

    private fun consumeDailyNoAdFallback(context: Context): Boolean {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDate = prefs.getString(KEY_NO_AD_FALLBACK_DATE, "")
        val currentCount = if (savedDate == today) prefs.getInt(KEY_NO_AD_FALLBACK_COUNT, 0) else 0

        if (currentCount >= MAX_DAILY_NO_AD_FALLBACKS) return false

        prefs.edit()
            .putString(KEY_NO_AD_FALLBACK_DATE, today)
            .putInt(KEY_NO_AD_FALLBACK_COUNT, currentCount + 1)
            .apply()
        return true
    }
}
