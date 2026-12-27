package com.example.core.whatsapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.example.core.audio.OggOpusMuxer

data class WhatsAppEnvironmentInfo(
    val isWhatsAppInstalled: Boolean,
    val whatsAppVersionName: String?,
    val isWhatsAppBusinessInstalled: Boolean,
    val whatsAppBusinessVersionName: String?,
    val canResolveStickerIntent: Boolean,
    val canResolveWhatsApp: Boolean = isWhatsAppInstalled,
    val canResolveBusiness: Boolean = isWhatsAppBusinessInstalled,
    val deviceOpusEncoderSupported: Boolean,
    val androidSdkInt: Int
) {
    val hasAnyWhatsApp: Boolean get() = isWhatsAppInstalled || isWhatsAppBusinessInstalled || canResolveStickerIntent
    val isBelowRecommendedVersion: Boolean
        get() {
            val version = whatsAppVersionName ?: whatsAppBusinessVersionName ?: return false
            return WhatsAppCompatibility.compareVersions(version, WhatsAppCompatibility.MIN_SOUND_STICKER_VERSION_NOTE) < 0
        }
}

object WhatsAppCompatibility {

    const val MIN_SOUND_STICKER_VERSION_NOTE = "2.25.9.78"

    fun compareVersions(a: String, b: String): Int {
        val partsA = a.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val partsB = b.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun inspect(context: Context): WhatsAppEnvironmentInfo {
        val pm = context.packageManager
        val waVersion = getPackageVersion(pm, WhatsAppSpec.PACKAGE_WHATSAPP)
        val waBizVersion = getPackageVersion(pm, WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS)
        val intent = Intent(WhatsAppSpec.ACTION_ENABLE_STICKER_PACK).apply {
            `package` = WhatsAppSpec.PACKAGE_WHATSAPP
        }
        val bizIntent = Intent(WhatsAppSpec.ACTION_ENABLE_STICKER_PACK).apply {
            `package` = WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS
        }
        val canWa = resolveIntentExists(pm, intent)
        val canBiz = resolveIntentExists(pm, bizIntent)
        val canAny = canWa || canBiz || resolveIntentExists(pm, Intent(WhatsAppSpec.ACTION_ENABLE_STICKER_PACK))
        return WhatsAppEnvironmentInfo(
            isWhatsAppInstalled = waVersion != null,
            whatsAppVersionName = waVersion,
            isWhatsAppBusinessInstalled = waBizVersion != null,
            whatsAppBusinessVersionName = waBizVersion,
            canResolveStickerIntent = canAny,
            canResolveWhatsApp = canWa,
            canResolveBusiness = canBiz,
            deviceOpusEncoderSupported = OggOpusMuxer.isDeviceOpusEncoderAvailable(),
            androidSdkInt = Build.VERSION.SDK_INT
        )
    }

    @Suppress("DEPRECATION")
    private fun getPackageVersion(pm: PackageManager, pkg: String): String? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)).versionName
            } else {
                pm.getPackageInfo(pkg, 0).versionName
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun resolveIntentExists(pm: PackageManager, intent: Intent): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)).isNotEmpty()
            } else {
                pm.queryIntentActivities(intent, 0).isNotEmpty()
            }
        }.getOrDefault(false)
    }
}
