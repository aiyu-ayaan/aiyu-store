package com.aiyu.store.data

import com.aiyu.store.BuildConfig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class Artifact(
    val platform: String,
    val arch: String,
    val url: String,
    val size: Long,
    val sha256: String,
    @SerialName("version_code") val versionCode: Long? = null,
    @SerialName("min_sdk") val minSdk: Int? = null,
    @SerialName("cert_sha256") val certSha256: String? = null,
)

@Serializable
data class Build(
    val platform: String,
    val channel: Channel,
    val version: String,
    @SerialName("published_at") val publishedAt: String,
    val artifacts: List<Artifact>,
)

/** In the order of how settled a release is. */
@Serializable
enum class Channel {
    @SerialName("stable") Stable,
    @SerialName("beta") Beta,
    @SerialName("alpha") Alpha,
}

@Serializable
data class App(
    val id: String,
    val name: String,
    val tagline: String,
    val category: String,
    val icon: String? = null,
    val color: String? = null,
    /** Where the app runs in a browser. */
    val web: String? = null,
    @SerialName("updated_at") val updatedAt: String,
    val builds: List<Build>,
) {
    /** The others are for a computer or the browser. The store shows them in a section of their own. */
    val forAndroid get() = builds.any { it.platform == ANDROID }

    /** `Linux, Windows, Web` */
    val runsOn get() = (builds.map { platformName(it.platform) }.distinct() + listOfNotNull(web?.let { "Web" })).joinToString()
}

@Serializable
data class Screenshot(val platform: String, val url: String, val width: Int, val height: Int)

@Serializable
data class Release(
    val version: String,
    val channel: Channel,
    @SerialName("published_at") val publishedAt: String,
    @SerialName("notes_html") val notesHtml: String,
)

@Serializable
data class AppPage(
    val id: String,
    /** Missing when the app is not open source. */
    val repository: String? = null,
    @SerialName("description_html") val descriptionHtml: String,
    val screenshots: List<Screenshot>,
    /** The launch video, a file on GitHub. */
    val video: String? = null,
    val releases: List<Release>,
)

@Serializable
private data class Catalog(val apps: List<App>)

/** `smart-home` reads as "Smart home". */
fun categoryName(slug: String) = slug.replaceFirstChar(Char::uppercase).replace('-', ' ')

fun platformName(platform: String) = platform.replaceFirstChar(Char::uppercase)

fun mediaUrl(path: String) = BuildConfig.STORE_URL + path

/** What the store keeps itself has no host in its address. */
fun fullUrl(url: String) = if (url.startsWith("/")) mediaUrl(url) else url

/** The store's server. Calls block, so they belong on an IO thread. */
class Api(private val kept: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun catalog(): List<App> {
        val text = read("catalog")
        val apps = parse(text)
        // Written beside and renamed, so a crash leaves the last good copy.
        val part = File(kept.path + ".part")
        part.writeText(text)
        part.renameTo(kept)
        return apps
    }

    /** What the store showed last time, for the first moment and for being offline. */
    fun keptCatalog(): List<App> = runCatching { parse(kept.readText()) }.getOrDefault(emptyList())

    fun page(id: String): AppPage = json.decodeFromString(read("apps/$id"))

    private fun parse(text: String) = json.decodeFromString<Catalog>(text).apps

    private fun read(path: String): String {
        val connection = URL("${BuildConfig.STORE_URL}/api/v1/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
