package com.example.domain.entitlement

/**
 * Modular entitlement interface mirroring the verified free/premium billing presence in the APK
 * without inventing subscription prices, quotas, product IDs, or fake checkout actions.
 */
data class EntitlementStatus(
    val isPremiumConfigured: Boolean = false,
    val tierLabel: String = "Local Free Tier",
    val detailNote: String = "Play Billing product IDs, prices, and feature quotas were not present in static APK inspection and require store verification before activation."
)

interface EntitlementService {
    fun currentStatus(): EntitlementStatus
}

class LocalEntitlementService : EntitlementService {
    override fun currentStatus(): EntitlementStatus = EntitlementStatus()
}
