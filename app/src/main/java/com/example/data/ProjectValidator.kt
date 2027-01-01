package com.example.data

import com.example.models.AppNameValidationError
import com.example.models.PackageNameValidationError

object ProjectValidator {
    private val PACKAGE_NAME_REGEX =
        Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")

    const val MAX_APP_NAME_LENGTH = 40

    fun validateAppName(appName: String): AppNameValidationError {
        val trimmed = appName.trim()
        return when {
            trimmed.isEmpty() -> AppNameValidationError.EMPTY
            trimmed.length > MAX_APP_NAME_LENGTH -> AppNameValidationError.TOO_LONG
            else -> AppNameValidationError.NONE
        }
    }

    fun validatePackageName(packageName: String): PackageNameValidationError {
        val normalized = packageName.trim()
        return if (normalized.isNotEmpty() && PACKAGE_NAME_REGEX.matches(normalized)) {
            PackageNameValidationError.NONE
        } else {
            PackageNameValidationError.INVALID_FORMAT
        }
    }

    fun isValidAppName(appName: String): Boolean =
        validateAppName(appName) == AppNameValidationError.NONE

    fun isValidPackageName(packageName: String): Boolean =
        validatePackageName(packageName) == PackageNameValidationError.NONE

    fun sanitizePackageInput(raw: String): String {
        return raw.lowercase().filter { ch ->
            ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '_'
        }
    }
}
