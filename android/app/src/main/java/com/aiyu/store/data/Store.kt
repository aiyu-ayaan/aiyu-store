package com.aiyu.store.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.aiyu.store.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

enum class Phase { Waiting, Download, Check, Install, Confirm }

/** One app on its way to the device. [ask] is Android's question, when it has one. */
data class Work(val phase: Phase, val done: Float = 0f, val ask: Intent? = null) {
    /** Needs the process to stay alive. Waiting for the person does not. */
    val active get() = phase != Phase.Confirm
}

enum class Load { Loading, Ready, Offline, Failed }

/** What is known about one app, for a row, a button and a page. */
data class View(val app: App, val build: Build?, val artifact: Artifact?, val installed: Installed?, val status: Status)

/** Everything the screens show and do. It lives as long as the process. */
class Store(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val api = Api(File(context.filesDir, "catalog.json"))
    private val installer = Installer(context)
    private val settings = context.getSharedPreferences("store", Context.MODE_PRIVATE)
    private val running = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val answers = ConcurrentHashMap<String, CompletableDeferred<Pair<Int, String?>>>()
    /** One download at a time, so the first is finished sooner. */
    private val line = Mutex()

    val catalog: StateFlow<List<App>> field = MutableStateFlow(emptyList())
    val load: StateFlow<Load> field = MutableStateFlow(Load.Loading)
    val installed: StateFlow<Map<String, Installed>> field = MutableStateFlow(emptyMap())
    val jobs: StateFlow<Map<String, Work>> field = MutableStateFlow(emptyMap())
    val problems: StateFlow<Map<String, String>> field = MutableStateFlow(emptyMap())
    val channels: StateFlow<Map<String, Channel>> field = MutableStateFlow(
        settings.all.mapNotNull { (key, value) -> Channel.entries.find { it.name == value }?.let { key to it } }.toMap(),
    )
    /** The app that was finished last, for one small celebration. */
    val finished: StateFlow<String?> field = MutableStateFlow(null)

    /** Set by the activity: Android lets only a visible app show its question. */
    var visible = false

    var welcomed: Boolean
        get() = settings.getBoolean(WELCOMED, false)
        set(value) = settings.edit { putBoolean(WELCOMED, value) }

    /** The store itself. It is no app of the lists: it has its place at the updates. */
    val self: String = context.packageName
    val version: Installed = installer.installed(self)!!

    /** The version of the store that the person does not want to be asked about again. */
    var skipped: String?
        get() = settings.getString(SKIPPED, null)
        set(value) = settings.edit { putString(SKIPPED, value) }

    fun ownChannel(channels: Map<String, Channel>) = channels[self] ?: channelOf(version.version)

    /** The store as the catalog knows it, or null when it is not in there, as with a development build. */
    fun own(apps: List<App>, channels: Map<String, Channel>): View? {
        val app = apps.find { it.id == self } ?: return null
        val found = ownUpdate(app.builds, version.code, ownChannel(channels), android.os.Build.SUPPORTED_ABIS.toList(), android.os.Build.VERSION.SDK_INT)
        return View(app, found?.first, found?.second, version, if (found == null) Status.Open else Status.Update)
    }

    init {
        scope.launch {
            withContext(Dispatchers.IO) {
                installer.clean()
                val kept = api.keptCatalog()
                catalog.compareAndSet(emptyList(), kept)
            }
            look()
            refresh()
        }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scope.launch { look() }
            }
        }
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_EXPORTED)
    }

    suspend fun refresh() {
        if (catalog.value.isEmpty()) load.value = Load.Loading
        try {
            catalog.value = withContext(Dispatchers.IO) { api.catalog() }
            load.value = Load.Ready
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { // no network, or an answer that is no catalog
            load.value = if (catalog.value.isEmpty()) Load.Failed else Load.Offline
        }
        look()
    }

    private val pages = ConcurrentHashMap<String, AppPage>()

    /** The page as it was loaded last, so that it is there at once on the way back. */
    fun kept(id: String): AppPage? = pages[id]

    suspend fun page(id: String): AppPage = withContext(Dispatchers.IO) { api.page(id) }.also { pages[id] = it }

    /** Asks Android what is installed. */
    suspend fun look() {
        val ids = catalog.value.map { it.id }
        installed.value = withContext(Dispatchers.IO) { ids.mapNotNull { id -> installer.installed(id)?.let { id to it } }.toMap() }
    }

    fun follow(id: String, channel: Channel) {
        channels.update { it + (id to channel) }
        settings.edit { putString(id, channel.name) }
    }

    fun install(view: View) {
        val id = view.app.id
        val artifact = view.artifact ?: return
        if (running.containsKey(id)) return
        problems.update { it - id }
        jobs.update { it + (id to Work(Phase.Waiting)) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val file = installer.target(artifact)
            var session: Int? = null
            try {
                if (!isOurs(artifact.url)) throw Stop(text(Refusal.Address))
                // Android would refuse it too, but only after the whole download.
                if (!installer.accepts(id, artifact.certSha256)) throw Stop(context.getString(R.string.problem_other_key))
                line.withLock {
                    phase(id, Work(Phase.Download))
                    withContext(Dispatchers.IO) {
                        val sha = installer.download(artifact, file) { phase(id, Work(Phase.Download, it)) }
                        phase(id, Work(Phase.Check, 1f))
                        refusal(id, artifact, file.length(), sha, installer.facts(file))?.let { throw Stop(text(it)) }
                    }
                }
                phase(id, Work(Phase.Install, 1f))
                val answer = CompletableDeferred<Pair<Int, String?>>().also { answers[id] = it }
                session = withContext(Dispatchers.IO) { installer.commit(id, file) }
                val (status, message) = answer.await()
                session = null
                if (status == PackageInstaller.STATUS_SUCCESS) finished.value = id
                else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) throw Stop(text(status, message)) // aborted: the person said no
            } catch (e: CancellationException) {
                session?.let(installer::abandon)
                throw e
            } catch (e: Stop) {
                problems.update { it + (id to e.message!!) }
            } catch (_: IOException) {
                problems.update { it + (id to context.getString(R.string.problem_download)) }
            } catch (e: Exception) {
                problems.update { it + (id to (e.message ?: context.getString(R.string.problem_install))) }
            } finally {
                file.delete()
                answers.remove(id)
                running.remove(id)
                Notices.clear(context, id)
                jobs.update { it - id }
            }
            look()
        }
        running[id] = job
        job.start()
        // Refused when the store is not on the screen. The download then goes on without a notification.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
    }

    fun cancel(id: String) = running[id]?.cancel()

    private fun phase(id: String, work: Work) = jobs.update { if (id in it) it + (id to work) else it }

    /** Android wants to ask the person. */
    fun ask(id: String, question: Intent) {
        question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        phase(id, Work(Phase.Confirm, 1f, question))
        if (visible) context.startActivity(question)
        else Notices.confirm(context, id, catalog.value.find { it.id == id }?.name ?: id, question)
    }

    fun answered(id: String, status: Int, message: String?) {
        // Without anybody waiting the process was started again meanwhile; look() shows the result.
        answers[id]?.complete(status to message)
        scope.launch { look() }
    }

    fun launchIntent(id: String): Intent? = context.packageManager.getLaunchIntentForPackage(id)

    private fun text(refusal: Refusal) = context.getString(
        when (refusal) {
            Refusal.Address -> R.string.problem_address
            Refusal.Size, Refusal.Checksum -> R.string.problem_checksum
            Refusal.Package, Refusal.Version, Refusal.Certificate -> R.string.problem_not_the_app
        },
    )

    private fun text(status: Int, message: String?) = when (status) {
        PackageInstaller.STATUS_FAILURE_STORAGE -> context.getString(R.string.problem_storage)
        PackageInstaller.STATUS_FAILURE_CONFLICT -> context.getString(R.string.problem_other_key)
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> context.getString(R.string.problem_incompatible)
        PackageInstaller.STATUS_FAILURE_BLOCKED -> context.getString(R.string.problem_blocked)
        else -> message ?: context.getString(R.string.problem_install)
    }

    /** Ends an installation with a sentence for the person. */
    private class Stop(message: String) : Exception(message)

    companion object {
        private const val WELCOMED = "welcomed"
        private const val SKIPPED = "skipped"

        fun view(app: App, installed: Installed?, channel: Channel?): View {
            val build = pickBuild(app.builds, channel ?: Channel.Stable)
            val artifact = build?.let { pickArtifact(it, android.os.Build.SUPPORTED_ABIS.toList(), android.os.Build.VERSION.SDK_INT) }
            return View(app, build, artifact, installed, status(installed?.code, artifact, app.web))
        }
    }
}
