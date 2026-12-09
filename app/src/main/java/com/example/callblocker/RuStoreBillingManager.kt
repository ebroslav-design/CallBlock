package com.example.callblocker

import android.content.Context
import android.content.Intent
import ru.rustore.sdk.billingclient.RuStoreBillingClient
import ru.rustore.sdk.billingclient.RuStoreBillingClientFactory
import ru.rustore.sdk.billingclient.model.purchase.PaymentResult
import ru.rustore.sdk.billingclient.usecase.PurchasesUseCase
import java.util.UUID

object RuStoreBillingManager {

    private const val CONSOLE_APP_ID = "YOUR_CONSOLE_APP_ID"
    const val PREMIUM_PRODUCT_ID = "premium_unlock"
    private const val DEEPLINK_SCHEME = "callblocker"

    private var billingClient: RuStoreBillingClient? = null
    private var purchasesUseCase: PurchasesUseCase? = null

    fun isConfigured(): Boolean = CONSOLE_APP_ID != "YOUR_CONSOLE_APP_ID"

    fun init(context: Context) {
        if (!isConfigured()) return
        try {
            billingClient = RuStoreBillingClientFactory.create(
                context = context.applicationContext,
                consoleApplicationId = CONSOLE_APP_ID,
                deeplinkScheme = DEEPLINK_SCHEME
            )
            purchasesUseCase = billingClient?.purchases
        } catch (e: Exception) {
            AppLogger.e("RuStoreBilling", "Init failed, continuing without billing", e)
        }
    }

    fun handleIntent(intent: Intent?) {
        try {
            billingClient?.onNewIntent(intent)
        } catch (e: Exception) {
            AppLogger.e("RuStoreBilling", "handleIntent failed", e)
        }
    }

    fun checkPremium(onResult: (Boolean) -> Unit) {
        if (!isConfigured() || purchasesUseCase == null) {
            onResult(false)
            return
        }
        try {
            purchasesUseCase?.getPurchases()
                ?.addOnSuccessListener { purchases ->
                    val hasPremium = purchases.any {
                        it.productId == PREMIUM_PRODUCT_ID &&
                        (it.purchaseState?.name == "CONFIRMED" || it.purchaseState?.name == "PAID")
                    }
                    onResult(hasPremium)
                }
                ?.addOnFailureListener {
                    AppLogger.e("RuStoreBilling", "getPurchases failed", it)
                    onResult(false)
                } ?: onResult(false)
        } catch (e: Exception) {
            AppLogger.e("RuStoreBilling", "checkPremium failed", e)
            onResult(false)
        }
    }

    fun purchasePremium(onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!isConfigured() || purchasesUseCase == null) {
            onError("Оплата RuStore не настроена (укажите CONSOLE_APP_ID)")
            return
        }
        try {
            purchasesUseCase?.purchaseProduct(
                productId = PREMIUM_PRODUCT_ID,
                orderId = UUID.randomUUID().toString(),
                quantity = 1,
                developerPayload = null
            )?.addOnSuccessListener { result: PaymentResult ->
                when (result) {
                    is PaymentResult.Success -> onSuccess()
                    is PaymentResult.Cancelled -> onError("Покупка отменена")
                    is PaymentResult.Failure -> onError("Платёж не прошёл")
                    else -> onError("Неизвестный статус оплаты")
                }
            }?.addOnFailureListener { error ->
                AppLogger.e("RuStoreBilling", "Purchase failed", error)
                onError(error.message ?: "Ошибка RuStore Billing")
            } ?: onError("RuStore Billing не инициализирован")
        } catch (e: Exception) {
            AppLogger.e("RuStoreBilling", "purchasePremium failed", e)
            onError("Критическая ошибка Billing: ${e.message}")
        }
    }
}
