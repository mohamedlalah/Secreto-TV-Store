package com.secreto.tvstore

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface Job {
    data class Downloading(val done: Long, val total: Long, val speed: Long = 0) : Job {
        val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
        val secondsLeft: Long? get() = if (speed > 0 && total > done) (total - done + speed - 1) / speed else null
    }
    data object Checking : Job
    data object Installing : Job
    data class Failed(val message: String) : Job
    data class Held(val message: String, val cert: String? = null) : Job
}

internal enum class SignatureRule { OK, KEY_CHANGED, SIBLING, OTHER_BUILD }

internal fun signatureRule(catalogCert: String?, fileCerts: Set<String>, installedCerts: Set<String>?, siblingRepo: String?, accepted: String? = null): SignatureRule {
    if (fileCerts.isNotEmpty() && catalogCert != null && catalogCert !in fileCerts && (accepted == null || accepted !in fileCerts)) return SignatureRule.KEY_CHANGED
    if (installedCerts != null && installedCerts.isNotEmpty() && fileCerts.isNotEmpty() && installedCerts.intersect(fileCerts).isEmpty()) {
        return if (siblingRepo != null) SignatureRule.SIBLING else SignatureRule.OTHER_BUILD
    }
    return SignatureRule.OK
}

internal enum class KeyStatus { MATCHES, IGNORED, DIFFERS }

internal fun keyStatus(catalogCert: String?, installedCerts: Set<String>, accepted: String?): KeyStatus = when {
    catalogCert == null || installedCerts.isEmpty() || catalogCert in installedCerts -> KeyStatus.MATCHES
    accepted != null && accepted in installedCerts -> KeyStatus.IGNORED
    else -> KeyStatus.DIFFERS
}

// Modified by SecretoTools, 2026: catalog-only installs and full APK verification (S-01). See NOTICE.md.
object Installer {
    val jobs = mutableStateMapOf<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun busy(id: String) = jobs[id].let { it is Job.Downloading || it == Job.Checking || it == Job.Installing }

    @Suppress("DEPRECATION")
    fun canInstall(ctx: Context) = if (Build.VERSION.SDK_INT >= 26) ctx.packageManager.canRequestPackageInstalls()
        else Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1

    fun openInstallPermission(ctx: Context) {
        val intent = (if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            else Intent(Settings.ACTION_SECURITY_SETTINGS))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    fun start(ctx: Context, app: App) {
        if (app.play) return // Google Play entries are opened in Google Play, never downloaded here.
        Lock.guard { begin(ctx, app) }
    }

    private fun allowed(ctx: Context, id: String): Boolean {
        if (canInstall(ctx)) return true
        val asked = (jobs[id] as? Job.Failed)?.message == str(R.string.err_allow_install)
        jobs[id] = Job.Failed(if (asked) str(R.string.err_allow_install_stuck, ctx.packageName) else str(R.string.err_allow_install))
        openInstallPermission(ctx)
        return false
    }

    private fun room(ctx: Context, id: String, file: File, size: Long): Boolean {
        val part = File(file.path + ".part")
        val need = spaceNeeded(size, maxOf(file.length(), part.length()))
        if (Device.freeBytes(ctx) < need) {
            val keep = jobs.filter { busy(it.key) }.keys
            Device.cacheDir(ctx).listFiles()
                ?.filter { f -> f != file && f != part && keep.none { f.name.startsWith("$it-") } }
                ?.forEach { it.delete() }
        }
        val free = Device.freeBytes(ctx)
        if (free >= need) return true
        jobs[id] = Job.Failed(str(R.string.err_space, Fmt.size(need), Fmt.size(free)))
        return false
    }

    /** A verification failure. The file is deleted and nothing is installed. */
    class Rejected(val failure: ApkVerify.Failure) : IOException(failure.name)

    fun message(f: ApkVerify.Failure, app: App): String = when (f) {
        ApkVerify.Failure.MISSING_HASH, ApkVerify.Failure.MALFORMED_HASH -> str(R.string.err_hash_missing, app.name)
        ApkVerify.Failure.SIZE_MISMATCH, ApkVerify.Failure.HASH_MISMATCH -> str(R.string.err_hash_mismatch)
        ApkVerify.Failure.UNREADABLE -> str(R.string.err_corrupt)
        ApkVerify.Failure.PACKAGE_MISMATCH -> str(R.string.err_package, app.name)
        ApkVerify.Failure.VERSION_MISMATCH -> str(R.string.err_version, app.name)
        ApkVerify.Failure.DOWNGRADE -> str(R.string.err_downgrade, app.name)
        ApkVerify.Failure.MISSING_CERT, ApkVerify.Failure.CERT_MISMATCH -> str(R.string.err_cert, app.name)
        ApkVerify.Failure.INSTALLED_SIGNER_MISMATCH -> str(R.string.held_other_build, app.name)
    }

    private fun quarantine(file: File) {
        File(file.path + ".part").delete()
        file.delete()
    }

    private fun begin(ctx: Context, requested: App) {
        val appCtx = ctx.applicationContext
        if (busy(requested.id)) return
        val app = CatalogRules.trusted(Catalog.apps, requested)?.takeIf { CatalogRules.installable(it) }
        if (app == null) {
            jobs[requested.id] = Job.Failed(str(R.string.err_untrusted))
            return
        }
        val apk = compatibleApk(app)
        if (apk == null) {
            jobs[app.id] = Job.Failed(unsupported(app) ?: str(R.string.err_incompatible))
            return
        }
        ApkVerify.expectedHashProblem(apk.sha256)?.let { jobs[app.id] = Job.Failed(message(it, app)); return }
        if (!allowed(ctx, app.id)) return
        val file = File(Device.cacheDir(appCtx), "${app.id}-${app.versionCode}-${apk.abi}.apk")
        if (!room(appCtx, app.id, file, apk.size)) return
        jobs[app.id] = Job.Downloading(0, apk.size)
        scope.launch {
            try {
                download(appCtx, apk, file) { done, total, speed -> jobs[app.id] = Job.Downloading(done, total, speed) }
                place(appCtx, app, apk, file)
            } catch (e: Rejected) {
                quarantine(file)
                jobs[app.id] = Job.Failed(message(e.failure, app))
            } catch (e: Exception) {
                jobs[app.id] = Job.Failed(e.message ?: str(R.string.err_generic))
            }
        }
    }

    private fun archiveOf(ctx: Context, file: File): ApkVerify.Archive? {
        val pi = runCatching { ctx.packageManager.getPackageArchiveInfo(file.path, 0) }.getOrNull() ?: return null
        return ApkVerify.Archive(pi.packageName, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi), Device.archiveCerts(ctx, file))
    }

    private suspend fun place(appCtx: Context, app: App, apk: Apk, file: File) {
        jobs[app.id] = Job.Checking
        val failure = withContext(Dispatchers.IO) {
            ApkVerify.checkFile(apk.sha256, apk.size, file)
                ?: ApkVerify.checkArchive(app.pkg, app.versionCode, app.certSha256, archiveOf(appCtx, file),
                    Device.installed(appCtx, app.pkg)?.let { ApkVerify.Current(it.versionCode, it.certs) })
        }
        if (failure == ApkVerify.Failure.INSTALLED_SIGNER_MISMATCH) {
            val installed = Device.installed(appCtx, app.pkg)
            val sibling = installed?.let { Catalog.sibling(app, it) }
            quarantine(file)
            jobs[app.id] = Job.Held(if (sibling != null) str(R.string.held_sibling, app.name, sibling.repo) else str(R.string.held_other_build, app.name))
            return
        }
        if (failure != null) throw Rejected(failure)
        expected[app.id] = apk.sha256!!
        jobs[app.id] = Job.Installing
        val session = try {
            withContext(Dispatchers.IO) { commit(appCtx, app, apk, file) }
        } catch (e: Rejected) {
            throw e
        } catch (e: Exception) {
            if (!handOff(appCtx, app.id, file)) throw e
            null
        }
        if (session != null) {
            current[app.id] = session
            delay(INSTALL_TIMEOUT)
            fun waiting() = current[app.id] == session && session !in answered && jobs[app.id] == Job.Installing
            while (waiting() && !onScreen) delay(RECHECK)
            if (waiting()) {
                runCatching { appCtx.packageManager.packageInstaller.abandonSession(session) }
                failed(app.id, str(R.string.err_install_timeout))
                settled(appCtx, app.id)
            }
        }
    }

    private const val MAX_TRIES = 3
    private const val INSTALL_TIMEOUT = 90_000L
    private const val RECHECK = 5_000L
    var onScreen = false
    private val current = HashMap<String, Int>()
    private val answered = HashSet<Int>()
    private val expected = HashMap<String, String>()

    fun answered(session: Int) {
        answered.add(session)
    }

    private class NonRetryable(msg: String) : IOException(msg)

    private suspend fun download(ctx: Context, apk: Apk, file: File, progress: (Long, Long, Long) -> Unit) {
        if (file.exists()) {
            if (withContext(Dispatchers.IO) { ApkVerify.checkFile(apk.sha256, apk.size, file) } == null) return
            file.delete()
        }
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        var attempt = 0
        while (true) {
            try {
                downloadAttempt(ctx, apk, part, progress)
                if (!part.renameTo(file)) throw IOException(str(R.string.err_save))
                break
            } catch (e: Exception) {
                if (++attempt >= MAX_TRIES || e is NonRetryable || e is Rejected) throw e
                delay(500L * (1L shl (attempt - 1)))
            }
        }
        withContext(Dispatchers.IO) { ApkVerify.checkFile(apk.sha256, apk.size, file) }?.let { throw Rejected(it) }
    }

    private suspend fun downloadAttempt(ctx: Context, apk: Apk, part: File, progress: (Long, Long, Long) -> Unit) {
        withContext(Dispatchers.IO) {
            if (apk.size > 0 && part.length() > apk.size) part.delete()
            val have = part.length()
            if (!CatalogRules.httpsUrl(apk.url)) throw NonRetryable(str(R.string.err_untrusted))
            val conn = (URL(apk.url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", Config.USER_AGENT)
                if (have > 0) setRequestProperty("Range", "bytes=$have-")
            }
            try {
                val code = conn.responseCode
                if (conn.url.protocol != "https") throw NonRetryable(str(R.string.err_untrusted))
                val resume = when {
                    code == HttpURLConnection.HTTP_PARTIAL -> true
                    code in 200..299 -> false
                    code == 416 -> { part.delete(); throw IOException(str(R.string.err_download_http, code)) }
                    code in 500..599 || code == 408 || code == 429 -> throw IOException(str(R.string.err_download_http, code))
                    else -> throw NonRetryable(str(R.string.err_download_http, code))
                }
                val base = if (resume) have else 0L
                if (!resume) part.delete()
                val total = apk.size
                var done = base
                var lastShown = base
                var shownAt = System.nanoTime()
                var speed = 0.0
                conn.inputStream.use { input ->
                    FileOutputStream(part, resume).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (total > 0 && done > total) {
                                part.delete()
                                throw Rejected(ApkVerify.Failure.SIZE_MISMATCH)
                            }
                            out.write(buf, 0, n)
                            val now = System.nanoTime()
                            val seconds = (now - shownAt) / 1e9
                            if (seconds >= 0.5) {
                                val recent = (done - lastShown) / seconds
                                speed = if (speed == 0.0) recent else speed * 0.7 + recent * 0.3
                                lastShown = done
                                shownAt = now
                                val d = done
                                val s = speed.toLong()
                                withContext(Dispatchers.Main) { progress(d, total, s) }
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Streams the verified file into the PackageInstaller session while hashing exactly the bytes written.
     * If they differ from the catalog hash (file replaced after verification), the session is abandoned.
     */
    /** Android 12+: updates of other apps may skip the prompt; a self-update must always ask the user. */
    internal fun userAction(pkg: String, self: String): Int =
        if (pkg == self) PackageInstaller.SessionParams.USER_ACTION_REQUIRED
        else PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED

    private fun commit(ctx: Context, app: App, apk: Apk, file: File): Int {
        val pi = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.pkg)
            setSize(file.length())
            // Documented API: Android only skips the prompt for updates of apps this store installed.
            // The store's own update always goes through Android's confirmation.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(userAction(app.pkg, ctx.packageName))
        }
        val sessionId = pi.createSession(params)
        try {
            pi.openSession(sessionId).use { session ->
                val written = session.openWrite("base.apk", 0, file.length()).use { out ->
                    val h = file.inputStream().use { ApkVerify.copyHashing(it, out) }
                    session.fsync(out)
                    h
                }
                if (!ApkVerify.sameHash(written, apk.sha256!!)) throw Rejected(ApkVerify.Failure.HASH_MISMATCH)
                val intent = Intent(ctx, InstallResultReceiver::class.java).putExtra("appId", app.id).putExtra("apk", file.path).putExtra("session", sessionId)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(ctx, sessionId, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { pi.abandonSession(sessionId) }
            throw e
        }
        return sessionId
    }

    /** Fallback to the system installer UI (API 24+ only), after re-checking the file hash. */
    fun handOff(ctx: Context, id: String, file: File): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < 24) error(str(R.string.err_blocked))
        val sha = expected[id] ?: error(str(R.string.err_untrusted))
        if (ApkVerify.checkFile(sha, -1, file) != null) error(str(R.string.err_hash_mismatch))
        val intent = Intent(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.apks", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(intent)
        jobs.remove(id)
    }.isSuccess

    private var confirming: String? = null
    private var confirmingSince = 0L
    private val waiting = ArrayDeque<Intent>()

    fun confirm(ctx: Context, result: Intent) {
        val id = result.getStringExtra("appId") ?: return
        if (confirming != null && confirming != id && System.currentTimeMillis() - confirmingSince < 120_000) {
            waiting.addLast(result)
            return
        }
        confirming = id
        confirmingSince = System.currentTimeMillis()
        val confirm = if (Build.VERSION.SDK_INT >= 33) {
            result.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") result.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        val shown = confirm != null && runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!shown) {
            val apk = result.getStringExtra("apk")?.let(::File)?.takeIf { it.parentFile == Device.cacheDir(ctx) }
            if (apk == null || !handOff(ctx, id, apk)) failed(id, str(R.string.err_blocked))
            settled(ctx, id)
        }
    }

    fun settled(ctx: Context, id: String) {
        if (confirming != id) return
        confirming = null
        waiting.removeFirstOrNull()?.let { confirm(ctx, it) }
    }

    fun finished(ctx: Context, id: String) {
        jobs.remove(id)
        Device.tick++
    }

    fun failed(id: String, message: String) {
        jobs[id] = Job.Failed(message)
        Device.tick++
    }

    fun cancelled(id: String) {
        if (jobs[id] == Job.Installing) jobs.remove(id)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("appId") ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Installer.answered(intent.getIntExtra("session", -1))
            Installer.settled(ctx, id)
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Installer.confirm(ctx, intent)
            PackageInstaller.STATUS_SUCCESS -> Installer.finished(ctx.applicationContext, id)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Installer.cancelled(id)
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                Installer.failed(id, str(R.string.err_conflict))
            PackageInstaller.STATUS_FAILURE_STORAGE -> Installer.failed(id, str(R.string.err_storage))
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Installer.failed(id, str(R.string.err_incompatible))
            else -> Installer.failed(id, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: str(R.string.err_generic))
        }
    }
}
