package com.example.core.whatsapp

/**
 * Verified official WhatsApp third-party sticker & Sound Stickers specifications
 * sourced from https://github.com/WhatsApp/stickers (Android & iOS documentation).
 */
object WhatsAppSpec {
    // Official Android Intent Contract
    const val ACTION_ENABLE_STICKER_PACK = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"
    const val EXTRA_STICKER_PACK_ID = "sticker_pack_id"
    const val EXTRA_STICKER_PACK_AUTHORITY = "sticker_pack_authority"
    const val EXTRA_STICKER_PACK_NAME = "sticker_pack_name"
    const val EXTRA_VALIDATION_ERROR = "validation_error"

    const val PACKAGE_WHATSAPP = "com.whatsapp"
    const val PACKAGE_WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    // ContentProvider URI Paths & Columns
    const val METADATA_PATH = "metadata"
    const val STICKERS_PATH = "stickers"
    const val STICKERS_ASSET_PATH = "stickers_asset"

    const val COL_PACK_IDENTIFIER = "sticker_pack_identifier"
    const val COL_PACK_NAME = "sticker_pack_name"
    const val COL_PACK_PUBLISHER = "sticker_pack_publisher"
    const val COL_PACK_ICON = "sticker_pack_icon"
    const val COL_ANDROID_PLAY_STORE_LINK = "android_play_store_link"
    const val COL_IOS_APP_DOWNLOAD_LINK = "ios_app_download_link"
    const val COL_PUBLISHER_EMAIL = "sticker_pack_publisher_email"
    const val COL_PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
    const val COL_PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
    const val COL_LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
    const val COL_IMAGE_DATA_VERSION = "image_data_version"
    const val COL_AVOID_CACHE = "avoid_cache"
    const val COL_ANIMATED_STICKER_PACK = "animated_sticker_pack"

    const val COL_STICKER_FILE_NAME = "sticker_file_name"
    const val COL_STICKER_EMOJI = "sticker_emoji"
    const val COL_STICKER_ACCESSIBILITY_TEXT = "sticker_accessibility_text"
    const val COL_STICKER_SOUND_FILE_NAME = "sticker_sound_file_name"

    // Strict Media Limits
    const val STICKER_WIDTH_PX = 512
    const val STICKER_HEIGHT_PX = 512
    const val TRAY_ICON_WIDTH_PX = 96
    const val TRAY_ICON_HEIGHT_PX = 96

    const val MAX_STATIC_STICKER_BYTES = 100L * 1024L // 100 KB
    const val MAX_ANIMATED_STICKER_BYTES = 500L * 1024L // 500 KB
    const val MAX_TRAY_ICON_BYTES = 50L * 1024L // 50 KB

    const val MIN_STICKERS_PER_PACK = 3
    const val MAX_STICKERS_PER_PACK = 30
    const val MAX_EMOJIS_PER_STICKER = 3
    const val RECOMMENDED_MARGIN_PX = 16

    // Sound Stickers (Optional Audio Attachment) Limits
    const val MAX_SOUND_DURATION_MS = 10_000L // 10.00 seconds
    const val MAX_SOUND_FILE_BYTES = 262_144L // 256 KB hard ceiling
    const val RECOMMENDED_SOUND_FILE_BYTES = 102_400L // 100 KB recommended
    const val MAX_SOUND_FILENAME_LENGTH = 128
    val ALLOWED_SOUND_EXTENSIONS = setOf("opus", "m4a")
}
