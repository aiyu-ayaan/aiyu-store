package com.aiyu.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickTest {
    private fun file(arch: String = "universal", code: Long = 6, sdk: Int = 26) =
        Artifact(ANDROID, arch, "https://github.com/aiyu-ayaan/tasker/releases/download/v1/Tasker.apk", 100, "a".repeat(64), code, sdk, "b".repeat(64))

    private fun build(version: String, channel: Channel, platform: String = ANDROID) = Build(platform, channel, version, "", listOf(file()))

    @Test
    fun `versions follow SemVer order`() {
        val sorted = listOf("0.0.1-alpha.2", "0.0.1-alpha.10", "0.0.1-beta.1", "0.0.1-beta.1.1", "0.0.1", "0.9.0", "0.10.0", "1.0.0-1", "1.0.0-rc.1", "1.0.0")
        assertEquals(sorted, sorted.reversed().sortedWith(VersionOrder))
        assertEquals(0, VersionOrder.compare("1.0.0+a", "1.0.0+b"))
    }

    @Test
    fun `the channel decides, and falls back when it is empty`() {
        val builds = listOf(build("1.0.0", Channel.Stable), build("2.0.0-beta.1", Channel.Beta), build("3.0.0", Channel.Stable, "linux"))
        assertEquals("1.0.0", pickBuild(builds, Channel.Stable)?.version)
        assertEquals("2.0.0-beta.1", pickBuild(builds, Channel.Beta)?.version)
        assertEquals("2.0.0", pickBuild(builds + build("2.0.0", Channel.Stable), Channel.Beta)?.version)
        assertEquals("0.1.0-alpha.6", pickBuild(listOf(build("0.1.0-alpha.6", Channel.Alpha)), Channel.Stable)?.version)
        assertNull(pickBuild(listOf(build("1.0.0", Channel.Stable, "linux")), Channel.Stable))
    }

    @Test
    fun `the store updates itself within its channel`() {
        fun own(version: String, channel: Channel, code: Long, platform: String = ANDROID) = build(version, channel, platform).copy(artifacts = listOf(file(code = code)))
        val builds = listOf(own("0.0.2-alpha.1", Channel.Alpha, 4), own("0.0.1", Channel.Stable, 3), own("0.0.1-beta.2", Channel.Beta, 2), own("0.0.3", Channel.Stable, 9, "linux"))
        fun offer(have: Long, channel: Channel) = ownUpdate(builds, have, channel, listOf("arm64-v8a"), 36)?.first?.version
        assertEquals("0.0.2-alpha.1", offer(1, Channel.Alpha))
        assertEquals("0.0.1", offer(2, Channel.Beta))
        assertNull(offer(3, Channel.Stable))
        assertNull(offer(4, Channel.Alpha))
        assertEquals(listOf(Channel.Stable, Channel.Beta, Channel.Beta, Channel.Alpha), listOf("1.0.0", "1.0.0-beta.1", "1.0.0-rc.1", "1.0.0-alpha.1").map(::channelOf))
    }

    @Test
    fun `the file fits the processor and the Android version`() {
        val split = build("1.0.0", Channel.Stable).copy(artifacts = listOf(file("armeabi-v7a"), file("arm64-v8a")))
        assertEquals("arm64-v8a", pickArtifact(split, listOf("arm64-v8a", "armeabi-v7a"), 36)?.arch)
        assertNull(pickArtifact(split, listOf("x86_64"), 36))
        assertNull(pickArtifact(split, listOf("arm64-v8a"), 25))
        assertEquals("universal", pickArtifact(split.copy(artifacts = split.artifacts + file()), listOf("x86_64"), 36)?.arch)
    }

    @Test
    fun `only a higher version code is an update`() {
        assertEquals(Status.Install, status(null, file()))
        assertEquals(Status.Update, status(5, file()))
        assertEquals(Status.Open, status(6, file()))
        assertEquals(Status.Open, status(7, file()))
        assertEquals(Status.Open, status(7, null))
        assertEquals(Status.Unavailable, status(null, null))
        assertEquals(Status.Web, status(null, null, "https://learn.test/"))
    }

    @Test
    fun `a file that is not the published one is refused`() {
        val good = ApkFacts("com.aiyu.tasker", 6, setOf("b".repeat(64)))
        fun check(artifact: Artifact = file(), size: Long = 100, sha: String = "A".repeat(64), apk: ApkFacts? = good) = refusal("com.aiyu.tasker", artifact, size, sha, apk)
        assertNull(check())
        assertEquals(Refusal.Address, check(file().copy(url = "https://github.com/aiyu-ayaan.example.com/x.apk")))
        assertEquals(Refusal.Address, check(file().copy(url = "https://github.com/aiyu-ayaan/../other/x.apk")))
        assertEquals(Refusal.Address, check(file().copy(url = "/files/../media/x.apk")))
        assertNull(check(file().copy(url = "/files/${"a".repeat(64)}/x.apk")))
        assertEquals(Refusal.Size, check(size = 99))
        assertEquals(Refusal.Checksum, check(sha = "c".repeat(64)))
        assertEquals(Refusal.Package, check(apk = null))
        assertEquals(Refusal.Package, check(apk = ApkFacts("com.other", 6, good.certificates)))
        assertEquals(Refusal.Version, check(apk = ApkFacts(good.id, 7, good.certificates)))
        assertEquals(Refusal.Certificate, check(apk = ApkFacts(good.id, 6, setOf("d".repeat(64)))))
        assertEquals(Refusal.Certificate, check(file().copy(certSha256 = null)))
    }
}
