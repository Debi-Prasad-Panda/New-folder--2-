package com.luminatv.app.core.security

class SecurityStorageException(
    message: String,
    val reason: Reason,
    cause: Throwable? = null
) : Exception(message, cause) {
    enum class Reason {
        KEYSTORE_UNAVAILABLE,
        ENCRYPTION_FAILED,
        DECRYPTION_FAILED,
        CORRUPT_DATA
    }
}
