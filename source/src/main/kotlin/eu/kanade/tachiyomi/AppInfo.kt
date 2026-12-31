package eu.kanade.tachiyomi

/** What extensions may ask about the app they run in. The version is that of the interface, not of Komanoki. */
@Suppress("UNUSED")
object AppInfo {
    fun getVersionCode(): Int = 24
    fun getVersionName(): String = "0.19.0"

    /** Image types the reader can show. */
    fun getSupportedImageMimeTypes(): List<String> = listOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/avif", "image/heif")
}
