package com.luminatv.app.core.security

interface ParentalPinManager {
    suspend fun isPinSet(): Boolean
    suspend fun setPin(pin: String)
    suspend fun verifyPin(pin: String): Boolean
    suspend fun clearPin()
}
