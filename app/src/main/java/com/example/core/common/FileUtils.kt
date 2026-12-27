package com.example.core.common

import java.util.Locale
import java.util.UUID

object FileUtils {
    private val safeNameRegex = Regex("[^a-zA-Z0-9_-]")

    fun sanitizeId(raw: String, fallbackPrefix: String = "item"): String {
        val cleaned = raw.lowercase(Locale.US)
            .replace(safeNameRegex, "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(48)
        return if (cleaned.isBlank()) {
            "${fallbackPrefix}_${UUID.randomUUID().toString().take(8)}"
        } else {
            cleaned
        }
    }

    fun uniqueFileName(prefix: String, extension: String): String {
        val ext = extension.trimStart('.').lowercase(Locale.US)
        val token = UUID.randomUUID().toString().replace("-", "").take(12)
        return "${sanitizeId(prefix)}_$token.$ext"
    }

    fun isSafeFileName(name: String): Boolean {
        if (name.isBlank() || name.length > 128) return false
        if (name == "." || name == ".." || name.startsWith('.')) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        if (name.any { it.code < 0x20 || it.code == 0x7F }) return false
        return true
    }

    fun extractExtension(nameOrPath: String): String {
        val clean = nameOrPath.substringBefore('?').substringBefore('#')
        val dot = clean.lastIndexOf('.')
        if (dot < 0 || dot == clean.lastIndex) return ""
        return clean.substring(dot + 1).lowercase(Locale.US)
    }
}
