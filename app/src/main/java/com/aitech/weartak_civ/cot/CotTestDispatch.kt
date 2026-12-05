package com.aitech.weartak_civ.cot

data class CotTestDispatch(
    val requestId: String,
    val route: CotRoute?,
    val generation: String,
    val deadlineElapsedMillis: Long,
    val processToken: String = currentProcessToken,
) {
    companion object {
        val currentProcessToken: String = java.util.UUID.randomUUID().toString()
    }
}
