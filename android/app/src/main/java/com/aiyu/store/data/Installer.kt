package com.aiyu.store.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.aiyu.store.store
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Installed(val version: String, val code: Long)

/** Files, packages and Android's installer. It decides nothing: see [Store] and [refusal]. */
class Installer(private val context: Context) {
    private val packages = context.packageManager
    private val folder = File(context.cacheDir, "downloads")

    fun installed(id: String): Installed? = runCatching {
        packages.getPackageInfo(id, 0).let { Installed(it.versionName.orEmpty(), PackageInfoCompat.getLongVersionCode(it)) }
    }.getOrNull()

    /** Whether an update signed with [certSha256] can replace the installed copy. True when there is none. */
    fun accepts(id: String, certSha256: String?): Boolean {
        if (installed(id) == null) return true
        if (certSha256 == null) return false
        val certificate = certSha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return PackageInfoCompat.hasSignatures(packages, id, mapOf(certificate to PackageManager.CERT_INPUT_SHA256), false)
    }

    fun target(artifact: Artifact) = File(folder.apply { mkdirs() }, "${artifact.sha256}.apk")

    /** Leaves nothing of earlier attempts behind. */
    fun clean() = folder.deleteRecursively()

    /** Returns the SHA-256 of what was written. */
    suspend fun download(artifact: Artifact, target: File, tell: (Float) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = URL(fullUrl(artifact.url)).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            var written = 0L
            var told = 0
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        written += read
                        if (written > artifact.size) break // larger than published: the size check refuses it
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        val step = (written * 200 / artifact.size).toInt()
                        if (step != told) {
                            told = step
                            tell(written.toFloat() / artifact.size)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        return digest.digest().hex()
    }

    fun facts(apk: File): ApkFacts? {
        @Suppress("DEPRECATION")
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = packages.getPackageArchiveInfo(apk.path, flag) ?: return null
        return ApkFacts(info.packageName, PackageInfoCompat.getLongVersionCode(info), certificates(info))
    }

    @Suppress("DEPRECATION")
    private fun certificates(info: PackageInfo): Set<String> {
        val signers = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.run { if (hasMultipleSigners()) apkContentsSigners else signingCertificateHistory }
        } else info.signatures
        return signers.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex() }.toSet()
    }

    /** Hands the file to Android. The answer comes to [InstallReceiver]. */
    fun commit(id: String, apk: File): Int {
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(id)
            setSize(apk.length())
            // Updates of apps that the store installed go through without a question. Android asks for all others.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val session = installer.createSession(params)
        try {
            installer.openSession(session).use { open ->
                open.openWrite("app.apk", 0, apk.length()).use { sink ->
                    apk.inputStream().use { it.copyTo(sink) }
                    open.fsync(sink)
                }
                val answer = Intent(context, InstallReceiver::class.java).putExtra(InstallReceiver.APP, id)
                val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0 // Android adds the result
                open.commit(PendingIntent.getBroadcast(context, session, answer, mutable or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
            }
        } catch (e: Exception) {
            abandon(session)
            throw e
        }
        return session
    }

    fun abandon(session: Int) {
        runCatching { packages.packageInstaller.abandonSession(session) }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(APP) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { context.store.ask(id, it) }
        } else {
            context.store.answered(id, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }

    companion object {
        const val APP = "app"
    }
}
