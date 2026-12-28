package com.aiyu.store.data

/* Which release of an app a device gets, and whether a file may be installed. Free of Android, so it is tested on its own. */

const val ANDROID = "android"

/**
 * App files come from the developer's releases or, as `/files/…`, from the store itself, whatever the catalog says.
 * A path that climbs out of there would start the same way.
 */
fun isOurs(url: String) = listOf("https://github.com/aiyu-ayaan/", "/files/").any(url::startsWith) && listOf("..", "%2e", "\\").none { it in url.lowercase() }

/** SemVer order. */
object VersionOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        val (coreA, preA) = split(a)
        val (coreB, preB) = split(b)
        for (i in 0..2) {
            val d = (coreA.getOrNull(i)?.toLongOrNull() ?: 0).compareTo(coreB.getOrNull(i)?.toLongOrNull() ?: 0)
            if (d != 0) return d
        }
        if (preA.isEmpty() || preB.isEmpty()) return preB.size - preA.size // a pre-release comes before its release
        for (i in 0 until minOf(preA.size, preB.size)) {
            val numA = preA[i].toLongOrNull()
            val numB = preB[i].toLongOrNull()
            val d = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1
                numB != null -> 1
                else -> preA[i].compareTo(preB[i])
            }
            if (d != 0) return d
        }
        return preA.size - preB.size
    }

    private fun split(version: String): Pair<List<String>, List<String>> {
        val text = version.substringBefore('+')
        val pre = text.substringAfter('-', "")
        return text.substringBefore('-').split('.') to if (pre.isEmpty()) emptyList() else pre.split('.')
    }
}

/**
 * The newest build in the followed channel. An app that has nothing there yet is offered from the next less stable
 * channel, so an app in alpha is not missing from the store.
 */
fun pickBuild(builds: List<Build>, channel: Channel, platform: String = ANDROID): Build? {
    val here = builds.filter { it.platform == platform }
    return Channel.entries.drop(channel.ordinal).firstNotNullOfOrNull { widest ->
        here.filter { it.channel <= widest }.maxWithOrNull(compareBy(VersionOrder) { it.version })
    }
}

/** The file for this processor, in the order the device prefers them. */
fun pickArtifact(build: Build, abis: List<String>, sdk: Int): Artifact? {
    val fits = build.artifacts.filter { (it.minSdk ?: 0) <= sdk && it.versionCode != null }
    return abis.firstNotNullOfOrNull { abi -> fits.find { it.arch == abi } } ?: fits.find { it.arch == "universal" }
}

/** The channel a version belongs to, as the server decides it. Whoever installed an alpha wants alphas. */
fun channelOf(version: String) = when {
    '-' !in version -> Channel.Stable
    Regex("-(beta|rc)\\b").containsMatchIn(version) -> Channel.Beta
    else -> Channel.Alpha
}

/**
 * What the store itself can update to: the newest build of the channel, or of a steadier one, that is newer than [have]
 * and has a file for this device. Unlike with apps there is no way down to a less stable channel.
 */
fun ownUpdate(builds: List<Build>, have: Long, channel: Channel, abis: List<String>, sdk: Int): Pair<Build, Artifact>? =
    builds.filter { it.platform == ANDROID && it.channel <= channel }
        .mapNotNull { build -> pickArtifact(build, abis, sdk)?.let { build to it } }
        .filter { (_, file) -> file.versionCode!! > have }
        .maxWithOrNull(compareBy(VersionOrder) { it.first.version })

enum class Status { Install, Update, Open, Web, Unavailable }

/** Android compares version codes, so the store does too. */
fun status(installedCode: Long?, artifact: Artifact?, web: String? = null): Status = when {
    installedCode != null && artifact?.versionCode != null && artifact.versionCode > installedCode -> Status.Update
    installedCode != null -> Status.Open
    artifact != null -> Status.Install
    web != null -> Status.Web
    else -> Status.Unavailable
}

enum class Refusal { Address, Size, Checksum, Package, Version, Certificate }

/** What a downloaded APK really is. */
class ApkFacts(val id: String, val versionCode: Long, val certificates: Set<String>)

/** Why a downloaded file must not be installed, or null. Android checks the signature itself as well. */
fun refusal(appId: String, artifact: Artifact, size: Long, sha256: String, apk: ApkFacts?): Refusal? = when {
    !isOurs(artifact.url) -> Refusal.Address
    size != artifact.size -> Refusal.Size
    !sha256.equals(artifact.sha256, ignoreCase = true) -> Refusal.Checksum
    apk?.id != appId -> Refusal.Package
    apk.versionCode != artifact.versionCode -> Refusal.Version
    artifact.certSha256?.lowercase() !in apk.certificates -> Refusal.Certificate
    else -> null
}
