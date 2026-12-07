package com.secreto.tvstore

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.StatFs
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Scan(val flagged: Int, val engines: Int, val date: String)
data class Apk(val name: String, val abi: String, val url: String, val size: Long, val sha256: String? = null, val scan: Scan? = null) {
    val report: String? get() = sha256?.let { "https://www.virustotal.com/gui/file/$it" }
}

internal fun spaceNeeded(size: Long, downloaded: Long): Long = (size - downloaded).coerceAtLeast(0L) + size + 20_000_000L
data class Release(val tag: String, val date: String)

data class AppArt(val banner: String?, val feature: String?, val icon: String?, val shots: List<String>) {
    val wall: String? get() = shots.firstOrNull() ?: feature ?: banner
    val tile: String? get() = banner ?: feature ?: shots.firstOrNull()
    val gallery: List<String> get() = (shots + listOfNotNull(feature, banner)).distinct()
}

data class App(
    val id: String,
    val repo: String,
    val name: String,
    val pkg: String,
    val versionCode: Long,
    val versionName: String?,
    val minSdk: Int?,
    val room: String,
    val note: String,
    val desc: String,
    val maker: String,
    val stars: Int,
    val licence: String?,
    val archived: Boolean,
    /** True when the text describes an IPTV / stream-aggregator app; such entries are rejected (CatalogRules.problem). */
    val iptv: Boolean,
    val version: String,
    val date: String,
    val certSha256: String?,
    val art: AppArt,
    val apks: List<Apk>,
    val releases: List<Release>,
    val forkOf: String?,
    val parentStars: Int,
    val added: String? = null,
    val basedOn: String? = null,
    val pushed: String? = null,
    val downloads: Int = 0,
    val perms: List<String> = emptyList(),
    val trend: Int = 0,
    val code: Int? = null,
    val collection: String? = null,
    /** How the app is distributed: [Distribution.GITHUB_APK] (verified APK download) or [Distribution.GOOGLE_PLAY] (listing only). */
    val distribution: String = Distribution.GITHUB_APK,
    val noteAr: String? = null,
    val descAr: String? = null,
    val noteFr: String? = null,
    val descFr: String? = null,
) {
    val runsHere: Boolean get() = unsupported(this) == null

    /** Google Play entries never enter the APK download or install pipeline; they only open the Play listing or the installed app. */
    val play: Boolean get() = distribution == Distribution.GOOGLE_PLAY
}

object Distribution {
    const val GITHUB_APK = "GITHUB_APK"
    const val GOOGLE_PLAY = "GOOGLE_PLAY"
    val ALL = setOf(GITHUB_APK, GOOGLE_PLAY)
}

/** The short line in the user's language (the catalog may carry an Arabic translation). */
/** The catalog's short line in the UI language (falls back to English). */
val App.line: String get() = when (L.lang) { "ar" -> noteAr ?: note; "fr" -> noteFr ?: note; else -> note }

/** The catalog's description in the UI language (falls back to English). */
val App.about: String get() = when (L.lang) { "ar" -> descAr ?: desc; "fr" -> descFr ?: desc; else -> desc }

data class Pack(val id: String, val title: String, val repos: List<String>) {
    val apps: List<App> get() = repos.mapNotNull { Catalog.byRepo(it) }
}

object Catalog {
    var apps by mutableStateOf<List<App>>(emptyList())
        internal set // set only by load/reload (and unit tests)
    var packs by mutableStateOf<List<Pack>>(emptyList())
        private set
    var generated: String = ""
        private set
    var trendSince: String? = null
        private set

    suspend fun load(ctx: Context) {
        if (apps.isNotEmpty()) return
        reload(ctx)
    }

    /** True when no catalog signed by a trusted key could be loaded. */
    var untrusted by mutableStateOf(false)
        private set

    private fun verified(data: ByteArray, sig: String, keys: Map<String, java.security.PublicKey>): JSONObject? {
        if (CatalogTrust.verify(data, sig, keys) == null) return null
        val root = JSONObject(String(data, Charsets.UTF_8))
        if (root.optString("format") != CatalogTrust.FORMAT || CatalogTrust.instant(root.optString("generated")) == null) return null
        return root
    }

    suspend fun reload(ctx: Context) {
        val keys = CatalogTrust.parseKeys(Config.CATALOG_KEYS)
        val loaded = withContext(Dispatchers.IO) {
            val bundled = runCatching {
                verified(ctx.assets.open("catalog.json").use { it.readBytes() }, ctx.assets.open("catalog.sig").bufferedReader().use { it.readText() }, keys)
            }.getOrNull()
            val stored = runCatching {
                verified(CatalogUpdate.file(ctx).readBytes(), CatalogUpdate.sigFile(ctx).readText(), keys)
            }.getOrNull()
            val root = listOfNotNull(bundled, stored).maxByOrNull { CatalogTrust.instant(it.getString("generated"))!! } ?: return@withContext null
            val list = root.getJSONArray("apps")
            root to (0 until list.length()).mapNotNull { i ->
                runCatching { parse(list.getJSONObject(i)) }.getOrNull()?.takeIf { CatalogRules.problem(it) == null }
            }
        }
        if (loaded == null) {
            untrusted = true
            return
        }
        val (root, list) = loaded
        untrusted = false
        generated = root.getString("generated")
        trendSince = root.optString("trendSince").ifEmpty { null }
        packs = root.optJSONArray("packs")?.objects()?.map { p ->
            Pack(p.getString("id"), p.getString("title"), p.getJSONArray("repos").let { r -> (0 until r.length()).map { r.getString(it) } })
        }.orEmpty()
        apps = list
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    internal fun parse(o: JSONObject): App {
        val distribution = o.optString("distribution", Distribution.GITHUB_APK)
        val play = distribution == Distribution.GOOGLE_PLAY
        val ar = o.optJSONObject("ar")
        val fr = o.optJSONObject("fr")
        val art = o.optJSONObject("art") ?: JSONObject()
        val shots = art.optJSONArray("shots")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        return App(
            id = o.getString("id"), repo = o.getString("repo"), name = o.getString("name"),
            pkg = o.getString("package"), versionCode = if (play) o.optLong("versionCode", 0) else o.getLong("versionCode"), versionName = o.str("versionName"),
            minSdk = if (o.has("minSdk") && !o.isNull("minSdk")) o.getInt("minSdk") else null,
            room = o.getString("room"), note = o.getString("note"), desc = o.optString("desc"),
            maker = o.getString("maker"), stars = o.optInt("stars"), licence = o.str("licence"),
            archived = o.optBoolean("archived"),
            iptv = CatalogRules.IPTV.containsMatchIn(listOf(o.getString("name"), o.getString("note"), o.optString("desc"), o.getString("repo"), o.getString("package"), o.optJSONArray("topics")?.toString().orEmpty()).joinToString(" ")),
            version = o.getString("version"), date = o.getString("date"),
            certSha256 = o.str("certSha256"),
            art = AppArt(art.str("banner"), art.str("feature"), art.str("icon"), shots),
            apks = (if (play) o.optJSONArray("apks") ?: JSONArray() else o.getJSONArray("apks")).objects().map {
                Apk(
                    it.getString("name"), it.getString("abi").let { a -> if (a == "any") abiOf(it.getString("name")) else a }, it.getString("url"), it.getLong("size"),
                    it.str("sha256"), it.optJSONObject("vt")?.let { v -> Scan(v.getInt("bad"), v.getInt("of"), v.getString("on")) },
                )
            },
            releases = (if (play) o.optJSONArray("releases") ?: JSONArray() else o.getJSONArray("releases")).objects().map { Release(it.getString("tag"), it.getString("date")) },
            forkOf = o.str("forkOf"), parentStars = o.optInt("parentStars"), added = o.str("added"), basedOn = o.str("basedOn"),
            pushed = o.str("pushed"), downloads = o.optInt("downloads"),
            perms = o.optJSONArray("perms")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            trend = o.optInt("trend"), code = if (o.has("code")) o.getInt("code") else null,
            collection = o.str("collection"),
            distribution = distribution,
            noteAr = ar?.str("note"), descAr = ar?.str("desc"),
            noteFr = fr?.str("note"), descFr = fr?.str("desc"),
        )
    }

    fun added(): List<App> {
        val since = runCatching { LocalDate.parse(generated.take(10)).minusDays(60).toString() }.getOrElse { return emptyList() }
        return visible.filter { (it.added ?: "") >= since }.sortedWith(compareByDescending<App> { it.added }.thenByDescending { it.stars })
    }

    /** What the store lists. Its own entry (self-update only, see SelfUpdate) is never shown as an app. */
    val visible: List<App> get() = apps.filter { it.pkg != BuildConfig.APPLICATION_ID }

    fun collection(name: String): List<App> = visible.filter { it.collection == name }

    /** Discover shelves by kind of app, in display order; each groups catalog rooms. Empty groups are not shown. */
    val groups: List<Pair<String, Set<String>>> = listOf(
        "media" to setOf("Video", "Video players", "Music", "Streaming", "Photos"),
        "tools" to setOf("Tools", "Other", "Smart home", "Reading", "Learning", "AI", "App stores", "Chat & social"),
        "files" to setOf("Files & downloads"),
        "launchers" to setOf("Launchers"),
        "browsers" to setOf("Browsers"),
        "screensavers" to setOf("Screensavers"),
        "games" to setOf("Games"),
        "network" to setOf("VPN & network"),
    )

    /** Apps of a shelf group; official apps are left out because they always have their own first row. */
    fun group(rooms: Set<String>): List<App> = visible.filter { it.room in rooms && it.collection != "official" }

    /** Recently released APK apps (Google Play entries carry no release date of their own). */
    fun recent(): List<App> = visible.filter { !it.play && it.date.isNotEmpty() }.sortedByDescending { it.date }

    fun trending(): List<App> = visible.filter { it.trend > 0 }.sortedByDescending { it.trend }

    fun byCode(code: String): App? = visible.firstOrNull { it.code?.toString() == code }

    fun forksOf(a: App): List<App> = apps.filter { it.forkOf == a.repo }

    fun byRepo(repo: String): App? = apps.firstOrNull { it.repo == repo }

    fun sibling(a: App, i: Installed): App? =
        apps.firstOrNull { it.pkg == a.pkg && it.id != a.id && it.certSha256 != null && it.certSha256 in i.certs }

    fun byId(id: String): App? = apps.firstOrNull { it.id == id }
}

object Help {
    private val brands = listOf("google", "sony", "xiaomi", "tcl", "philips", "hisense", "nvidia", "amazon", "onn", "jio", "airtel", "tata", "skyworth", "toshiba", "sharp", "panasonic")
    private val operators = setOf("jio", "airtel", "tata")

    val brand: String get() = Build.MANUFACTURER.lowercase().let { m -> brands.firstOrNull { it in m } ?: "other" }
    val operator: Boolean get() = brand in operators || Build.MODEL.lowercase().let { "jio" in it || "airtel" in it }

    fun applies(message: String) = message in listOf(
        str(R.string.err_allow_install), str(R.string.err_blocked), str(R.string.err_install_timeout),
    ) || message.startsWith(str(R.string.err_allow_install_stuck, "").take(20))
}

object CatalogUpdate {
    private const val EVERY = 12 * 60 * 60 * 1000L

    var news by mutableStateOf<List<App>>(emptyList())

    fun file(ctx: Context) = File(ctx.filesDir, "catalog.json")
    fun sigFile(ctx: Context) = File(ctx.filesDir, "catalog.sig")

    enum class Result { NEWER, CURRENT, FAILED, SKIPPED }

    /**
     * Fetches a newer catalog from Config.CATALOG_URL; it is stored only if signed by a trusted key, fresh and newer.
     * Automatic checks (app start/resume) run at most every 12 hours; [force] is the manual "Check now" in Settings.
     * A failed fetch is retried at the next start; an invalid, expired or replayed catalog is never stored.
     */
    suspend fun check(ctx: Context, force: Boolean = false): Result {
        val base = Config.CATALOG_URL
        if (!CatalogRules.httpsUrl(base)) return Result.SKIPPED
        val prefs = ctx.getSharedPreferences("catalog", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("at", 0) < EVERY) return Result.SKIPPED
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                val latest = JSONObject(fetchText(base + "version.json")).getString("generated")
                val have = CatalogTrust.instant(Catalog.generated)
                if (have != null && CatalogTrust.instant(latest)?.isAfter(have) != true) return@runCatching false
                val bytes = fetchBytes(base + "catalog.json")
                val sig = fetchText(base + "catalog.sig")
                if (CatalogTrust.verify(bytes, sig, CatalogTrust.parseKeys(Config.CATALOG_KEYS)) == null) return@runCatching false
                val root = JSONObject(String(bytes, Charsets.UTF_8))
                if (root.optString("format") != CatalogTrust.FORMAT) return@runCatching false
                val ok = CatalogTrust.freshness(root.optString("generated"), root.optString("expires"), java.time.Instant.now(), Catalog.generated.ifEmpty { null })
                if (ok != CatalogTrust.Freshness.OK) return@runCatching false
                File(sigFile(ctx).path + ".part").apply { writeText(sig) }.renameTo(sigFile(ctx))
                File(file(ctx).path + ".part").apply { writeBytes(bytes) }.renameTo(file(ctx))
            }.getOrNull()
        } ?: return Result.FAILED
        prefs.edit().putLong("at", now).apply()
        if (!fresh) return Result.CURRENT
        val known = Catalog.visible.mapTo(HashSet()) { it.repo.lowercase() }
        Catalog.reload(ctx)
        if (known.isNotEmpty()) news = added(known, Catalog.visible)
        return Result.NEWER
    }

    internal fun added(known: Set<String>, apps: List<App>) =
        apps.filter { it.forkOf == null && it.repo.lowercase() !in known }.sortedByDescending { it.stars }

    /** Raw ECDSA P-256/SHA-256 check (kept from upstream; CatalogTrust adds key ids, freshness and replay checks). */
    internal fun verify(data: ByteArray, sig: ByteArray, key: java.security.PublicKey): Boolean = runCatching {
        java.security.Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(data)
            verify(sig)
        }
    }.getOrDefault(false)
}

/** Self-update comes only from this app's own entry in the authenticated catalog (same verification as any app). */
object SelfUpdate {
    val app: App? get() = Catalog.apps.firstOrNull { it.pkg == BuildConfig.APPLICATION_ID && !it.play }

    fun ready(ctx: Context): Boolean = app?.let { a -> Device.installed(ctx, a.pkg)?.let { it.versionCode < a.versionCode } } == true

    /** Automatic prompt: on, newer, and not already answered "Later" for this version (no repeated prompts). */
    fun shouldPrompt(ctx: Context): Boolean =
        Prefs.autoCheckSelf && ready(ctx) && app?.let { ignoredTag(ctx) != it.version } == true

    /** Set by the manual "Check now": shows the dialog even for a version the user postponed. */
    var requested by mutableStateOf(false)

    fun ignore(ctx: Context, tag: String) {
        selfPrefs(ctx).edit().putString("ignored", tag).apply()
    }

    private fun ignoredTag(ctx: Context): String? = selfPrefs(ctx).getString("ignored", null)

    private fun selfPrefs(ctx: Context) = ctx.getSharedPreferences("self", Context.MODE_PRIVATE)

    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

}

private const val MAX_CATALOG_BYTES = 32L * 1024 * 1024

fun fetchBytes(url: String): ByteArray {
    val conn = URL(url).openConnection() as HttpURLConnection
    return try {
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", Config.USER_AGENT)
        if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
        conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_CATALOG_BYTES) error("too large")
            }
            out.toByteArray()
        }
    } finally {
        conn.disconnect()
    }
}

class RateLimited(val until: Long) : java.io.IOException("GitHub rate limit")

fun fetchText(url: String): String {
    if (url.startsWith(GitHub.API) && GitHub.limited) throw RateLimited(GitHub.limitedUntil)
    val conn = URL(url).openConnection() as HttpURLConnection
    return try {
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", Config.USER_AGENT)
        val code = conn.responseCode
        if ((code == 403 || code == 429) && url.startsWith(GitHub.API) && conn.getHeaderField("X-RateLimit-Remaining") == "0") {
            val reset = conn.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()?.times(1000) ?: (System.currentTimeMillis() + 60 * 60 * 1000L)
            GitHub.limitedUntil = reset
            throw RateLimited(reset)
        }
        if (code !in 200..299) error("HTTP $code")
        conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

data class ReleaseInfo(val tag: String, val notes: String, val apks: List<Apk>, val date: String = "")

object GitHub {
    const val API = "https://api.github.com/"
    private const val KEPT = 400
    private val releases = HashMap<String, ReleaseInfo>()
    private var saved: File? = null

    var limitedUntil by mutableLongStateOf(0L)
    val limited get() = System.currentTimeMillis() < limitedUntil

    fun limitMessage() = str(R.string.github_limit, java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(limitedUntil)))

    fun init(ctx: Context) = use(File(ctx.filesDir, "releases"))

    internal fun use(dir: File) {
        saved = dir.apply { mkdirs() }
    }

    private fun savedFile(key: String) = saved?.let { File(it, java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { b -> "%02x".format(b) } + ".json") }

    internal fun load(key: String): ReleaseInfo? = runCatching {
        val o = JSONObject(savedFile(key)!!.readText())
        ReleaseInfo(o.getString("tag"), o.getString("notes"), o.getJSONArray("apks").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { Apk(it.getString("name"), it.getString("abi"), it.getString("url"), it.getLong("size")) }
        }, o.optString("date"))
    }.getOrNull()

    internal fun keep(key: String, info: ReleaseInfo) {
        val dir = saved ?: return
        runCatching {
            val apks = JSONArray(info.apks.map { JSONObject().put("name", it.name).put("abi", it.abi).put("url", it.url).put("size", it.size) })
            savedFile(key)!!.writeText(JSONObject().put("tag", info.tag).put("notes", info.notes).put("date", info.date).put("apks", apks).toString())
            val files = dir.listFiles().orEmpty()
            if (files.size > KEPT) files.sortedBy { it.lastModified() }.take(files.size - KEPT).forEach { it.delete() }
        }
    }
    private val shots = HashMap<String, List<String>>()
    private val skip = Regex("debug|unsigned|(^|[-_.])root[-_.]|geckoIncluded|test", RegexOption.IGNORE_CASE)
    private val tvHint = Regex("(^|[-_.])(tv|androidtv|atv|leanback|firetv)([-_.]|$)", RegexOption.IGNORE_CASE)
    private val phoneHint = Regex("(^|[-_.])(mobile|phone|wear|auto)([-_.]|$)", RegexOption.IGNORE_CASE)
    private val notShot = Regex(
        "shields\\.io|badge|/workflows/|codecov|logo|icon|favicon|banner|sponsor|buymeacoffee|ko-fi|paypal|liberapay|opencollective|" +
            "google-play|play\\.google|f-droid|fdroid|get-it-on|izzy|obtainium|star-history|contrib\\.rocks|readme-stats|visitor|emoji|\\.svg",
        RegexOption.IGNORE_CASE,
    )

    suspend fun release(repo: String, tag: String): ReleaseInfo? {
        val key = "$repo@$tag"
        releases[key]?.let { return it }
        val info = withContext(Dispatchers.IO) {
            load(key) ?: runCatching {
                val o = JSONObject(fetchText("${API}repos/$repo/releases/tags/${java.net.URLEncoder.encode(tag, "UTF-8")}"))
                info(o, tag).also { keep(key, it) }
            }.getOrNull()
        } ?: return null
        releases[key] = info
        return info
    }

    suspend fun latest(repo: String): ReleaseInfo? {
        val key = "$repo@latest"
        releases[key]?.let { return it }
        val info = withContext(Dispatchers.IO) {
            runCatching {
                val o = JSONObject(fetchText("${API}repos/$repo/releases/latest"))
                if (o.optBoolean("prerelease") || o.optBoolean("draft")) null else info(o, o.getString("tag_name"))
            }.getOrNull()
        } ?: return null
        releases[key] = info
        return info
    }

    private fun info(o: JSONObject, tag: String): ReleaseInfo {
        val assets = o.getJSONArray("assets")
        val all = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.getString("name").endsWith(".apk", true) && !skip.containsMatchIn(it.getString("name")) }
            .map { Apk(it.getString("name"), abiOf(it.getString("name")), it.getString("browser_download_url"), it.getLong("size")) }
        val tv = all.filter { tvHint.containsMatchIn(it.name) }
        val apks = tv.ifEmpty { all.filterNot { phoneHint.containsMatchIn(it.name) }.ifEmpty { all } }
        return ReleaseInfo(tag, plain(o.optString("body")), apks, o.optString("published_at").take(10))
    }

    suspend fun screenshots(repo: String): List<String> {
        shots[repo]?.let { return it }
        val found = withContext(Dispatchers.IO) {
            listOf("README.md", "readme.md", "Readme.md").firstNotNullOfOrNull { name ->
                runCatching { fetchText("https://raw.githubusercontent.com/$repo/HEAD/$name") }.getOrNull()
            }?.let { imagesIn(repo, it) }
        } ?: return emptyList()
        shots[repo] = found
        return found
    }

    private fun imagesIn(repo: String, md: String): List<String> {
        val markdown = Regex("!\\[[^\\]]*]\\(\\s*<?([^)\\s>]+)").findAll(md).map { it.range.first to it.groupValues[1] }
        val html = Regex("<img[^>]+src=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).findAll(md).map { it.range.first to it.groupValues[1] }
        return (markdown + html).sortedBy { it.first }.map { resolve(repo, it.second) }
            .filter { url ->
                githubImage(url) && !notShot.containsMatchIn(url) && (Regex("\\.(png|jpe?g|webp|gif)($|\\?)", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
                    "user-attachments/assets" in url || "user-images.githubusercontent.com" in url)
            }
            .distinct().take(8).toList()
    }

    private fun githubImage(url: String): Boolean = CatalogRules.httpsUrl(url) &&
        runCatching { java.net.URI(url).host }.getOrNull()?.let { it == "github.com" || it.endsWith(".githubusercontent.com") } == true

    private fun resolve(repo: String, src: String): String {
        val blob = Regex("^https?://github\\.com/([^/]+/[^/]+)/(?:blob|raw)/(.+?)(\\?.*)?$").find(src)
        return when {
            blob != null -> "https://raw.githubusercontent.com/${blob.groupValues[1]}/${blob.groupValues[2]}"
            src.startsWith("http") -> src
            src.startsWith("//") -> "https:$src"
            else -> "https://raw.githubusercontent.com/$repo/HEAD/${src.removePrefix("./").removePrefix("/")}"
        }
    }

    private fun plain(md: String): String {
        val lines = md.replace("\r", "").lineSequence().map { it.trim() }
            .filterNot { it.startsWith("<!--") || it.startsWith("![") || it.matches(Regex("^([-*_])\\1{2,}$")) || "Full Changelog" in it }
            .map { line ->
                line.replace(Regex("^#{1,6}\\s*"), "")
                    .replace(Regex("^[*+-]\\s+"), "• ")
                    .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
                    .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
                    .replace(Regex("<[^>]+>"), "")
                    .replace(Regex("(\\*\\*|__|`)"), "")
                    .replace(Regex("https?://\\S+"), "")
                    .trim()
            }
        val out = mutableListOf<String>()
        for (l in lines) if (l.isNotEmpty() || (out.isNotEmpty() && out.last().isNotEmpty())) out.add(l)
        return out.joinToString("\n").trim()
    }
}

fun abiOf(name: String): String {
    val n = name.lowercase()
    listOf("arm64-v8a", "armeabi-v7a", "x86_64").firstOrNull { it in n }?.let { return it }
    return when {
        "arm64" in n || "aarch64" in n -> "arm64-v8a"
        "armv7" in n || "arm32" in n -> "armeabi-v7a"
        Regex("(^|[-_.])(x64|x86-64|amd64)([-_.]|$)").containsMatchIn(n) -> "x86_64"
        "x86" in n -> "x86"
        "universal" in n -> "universal"
        else -> "any"
    }
}

fun unsupported(app: App): String? {
    val sdk = app.minSdk ?: 0
    if (sdk > Build.VERSION.SDK_INT) return str(R.string.unsupported_android, app.name, androidName(sdk), androidName(Build.VERSION.SDK_INT))
    if (app.apks.isNotEmpty() && app.apks.none { it.abi in Build.SUPPORTED_ABIS || it.abi == "any" || it.abi == "universal" }) {
        return str(R.string.unsupported_cpu, app.name, app.apks.map { abiLabel(it.abi) }.distinct().joinToString(", "), abiLabel(Build.SUPPORTED_ABIS.first()))
    }
    return null
}

/** The APK to install on this device, or null when no variant is compatible (never offer an incompatible one). */
fun compatibleApk(app: App, supported: List<String> = Build.SUPPORTED_ABIS.toList(), sdk: Int = Build.VERSION.SDK_INT): Apk? {
    if (app.play || (app.minSdk ?: 0) > sdk) return null
    for (abi in supported) app.apks.firstOrNull { it.abi == abi }?.let { return it }
    return app.apks.firstOrNull { it.abi == "universal" } ?: app.apks.firstOrNull { it.abi == "any" }
}

fun pickApk(app: App, supported: List<String> = Build.SUPPORTED_ABIS.toList()): Apk {
    for (abi in supported) app.apks.firstOrNull { it.abi == abi }?.let { return it }
    return app.apks.firstOrNull { it.abi == "universal" } ?: app.apks.firstOrNull { it.abi == "any" } ?: app.apks.first()
}

object L {
    private lateinit var app: Context
    private var current by mutableStateOf<android.content.res.Resources?>(null)
    val res: android.content.res.Resources get() = current!!

    fun init(ctx: Context) {
        app = ctx.applicationContext
        use(Prefs.languages[Prefs.language])
    }

    fun use(tag: String) {
        @Suppress("DEPRECATION")
        val system = android.content.res.Resources.getSystem().configuration.let { if (Build.VERSION.SDK_INT >= 24) it.locales[0] else it.locale }
        val picked = if (tag.isEmpty()) system else Locale.forLanguageTag(tag)
        val locale = if (picked.language == "ar") Locale.Builder().setLocale(picked).setUnicodeLocaleKeyword("nu", "latn").build() else picked
        Locale.setDefault(locale)
        val config = android.content.res.Configuration(app.resources.configuration).apply { setLocale(locale) }
        current = app.createConfigurationContext(config).resources
    }

    val rtl get() = res.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL

    val arabic: Boolean get() = lang == "ar"

    /** Language of the UI right now: "ar", "fr", "en"…, or "" before init. */
    val lang: String get() = if (current == null) "" else Locale.getDefault().language

    fun wrap(s: String): String = when {
        !rtl -> s
        s.firstNotNullOfOrNull { strong(it) } == true -> "\u200F$s\u200F"
        else -> "\u2066$s\u2069"
    }

    private fun strong(c: Char): Boolean? = when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
        else -> null
    }

    fun isolate(args: Array<out Any>): Array<out Any> =
        if (rtl) Array(args.size) { args[it].let { a -> if (a is String) wrap(a) else a } } else args

    fun name(tag: String): String =
        if (tag.isEmpty()) str(R.string.lang_match)
        else Locale.forLanguageTag(tag).let { it.getDisplayName(it).replaceFirstChar { c -> c.titlecase(it) } }
}

fun str(id: Int, vararg args: Any): String = L.res.getString(id, *L.isolate(args))
fun plural(id: Int, n: Int, vararg args: Any): String = L.res.getQuantityString(id, n, *L.isolate(args))

private val roomNames = mapOf(
    "Launchers" to R.string.room_launchers, "Screensavers" to R.string.room_screensavers, "VPN & network" to R.string.room_vpn,
    "Streaming" to R.string.room_streaming, "Video players" to R.string.room_players, "App stores" to R.string.room_stores, "Games" to R.string.room_games,
    "Music" to R.string.room_music, "Video" to R.string.room_video, "Smart home" to R.string.room_home,
    "Photos" to R.string.room_photos, "Reading" to R.string.room_reading, "Learning" to R.string.room_learning,
    "Chat & social" to R.string.room_chat, "AI" to R.string.room_ai, "Browsers" to R.string.room_browsers,
    "Files & downloads" to R.string.room_files, "Tools" to R.string.room_tools, "Other" to R.string.room_other,
)

fun roomName(room: String) = roomNames[room]?.let { str(it) } ?: room

fun abiLabel(abi: String): String = when (abi) {
    "arm64-v8a" -> str(R.string.abi_arm64)
    "armeabi-v7a" -> str(R.string.abi_arm32)
    "x86_64" -> str(R.string.abi_x86_64)
    "x86" -> "x86"
    else -> abi
}

private val androidNames = mapOf(
    21 to "5", 22 to "5.1", 23 to "6", 24 to "7", 25 to "7.1", 26 to "8", 27 to "8.1", 28 to "9",
    29 to "10", 30 to "11", 31 to "12", 32 to "12L", 33 to "13", 34 to "14", 35 to "15", 36 to "16",
)

fun androidName(sdk: Int) = "Android ${androidNames[sdk] ?: "API $sdk"}"

object Fmt {
    private fun fmt(pattern: Int, d: String) =
        LocalDate.parse(d.take(10)).format(DateTimeFormatter.ofPattern(str(pattern), Locale.getDefault()))
    fun date(d: String) = fmt(R.string.fmt_date, d)
    fun shortDate(d: String) = fmt(R.string.fmt_short_date, d)
    fun monthYear(d: String) = fmt(R.string.fmt_month_year, d)
    /** French writes octets: Mo / Go / ko. */
    private fun unit(en: String): String = if (L.lang == "fr") en.replace("KB", "ko").replace('B', 'o') else en
    fun mb(bytes: Long): String = L.wrap(String.format(Locale.getDefault(), "%.1f " + unit("MB"), bytes / 1_000_000.0))
    fun gb(bytes: Long): String = L.wrap(String.format(Locale.getDefault(), "%.1f " + unit("GB"), bytes / 1_000_000_000.0))
    fun size(bytes: Long): String = if (bytes >= 1_000_000_000) gb(bytes) else mb(bytes)
    fun speed(perSecond: Long): String = L.wrap(
        if (perSecond >= 1_000_000) String.format(Locale.getDefault(), "%.1f " + unit("MB") + "/s", perSecond / 1_000_000.0)
        else String.format(Locale.getDefault(), "%d " + unit("KB") + "/s", maxOf(perSecond / 1000, 1))
    )
    fun eta(seconds: Long): String = when {
        seconds < 60 -> str(R.string.eta_seconds, maxOf(seconds, 1L))
        seconds < 3600 -> str(R.string.eta_minutes, (seconds + 30) / 60)
        else -> str(R.string.eta_hours, seconds / 3600, seconds % 3600 / 60)
    }
    fun count(n: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)
    fun downloads(n: Int): String = "↓ " + if (n >= 1_000_000) String.format(Locale.getDefault(), "%.1fM", n / 1_000_000.0).replace(Regex("[.,]0M$"), "M") else stars(n)
    fun stars(n: Int): String = if (n >= 1000) String.format(Locale.getDefault(), "%.1fk", n / 1000.0).replace(Regex("[.,]0k$"), "k") else "$n"
}

object Images {
    private val memory = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val locks = HashMap<String, Mutex>()
    private lateinit var dir: File

    fun init(ctx: Context) { dir = File(ctx.cacheDir, "img").apply { mkdirs() } }

    fun cached(url: String, maxWidth: Int): ImageBitmap? = memory.get("$maxWidth|$url")

    suspend fun load(url: String, maxWidth: Int): ImageBitmap? {
        val key = "$maxWidth|$url"
        memory.get(key)?.let { return it }
        val lock = synchronized(locks) { locks.getOrPut(url) { Mutex() } }
        return lock.withLock {
            memory.get(key) ?: withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(dir, hash(url))
                    if (!file.exists()) download(url, file)
                    decode(file, maxWidth)?.also { memory.put(key, it) }
                }.getOrNull()
            }
        }
    }

    private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

    private fun download(url: String, file: File) {
        if (!CatalogRules.httpsUrl(url)) return
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", Config.USER_AGENT)
        }
        try {
            if (conn.responseCode !in 200..299) return
            val part = File(file.path + ".part")
            var total = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMAGE_BYTES) { out.close(); part.delete(); return }
                        out.write(buf, 0, n)
                    }
                }
            }
            part.renameTo(file)
        } finally {
            conn.disconnect()
        }
    }

    private fun decode(file: File, maxWidth: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

data class Installed(val versionCode: Long, val versionName: String?, val certs: Set<String>, val system: Boolean = false)

object Device {
    var tick by mutableIntStateOf(0)

    private var snapshotTick = -1
    private var snapshot: Map<String, Installed> = emptyMap()

    fun all(ctx: Context): Map<String, Installed> {
        if (snapshotTick != tick) {
            @Suppress("DEPRECATION")
            snapshot = ctx.packageManager.getInstalledPackages(if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
                .associate { it.packageName to Installed(androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it), it.versionName, certs(it), (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0) }
            snapshotTick = tick
        }
        return snapshot
    }

    fun installed(ctx: Context, pkg: String): Installed? = all(ctx)[pkg]

    fun installedAs(ctx: Context, a: App): Installed? = installed(ctx, a.pkg)?.takeIf { i ->
        a.certSha256 == null || i.certs.isEmpty() || a.certSha256 in i.certs || Catalog.sibling(a, i) == null
    }

    fun archiveCerts(ctx: Context, file: File): Set<String> {
        val pm = ctx.packageManager
        val pi = if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) else null
        val viaSigning = pi?.let { certs(it) }.orEmpty()
        if (viaSigning.isNotEmpty()) return viaSigning
        @Suppress("DEPRECATION")
        val old = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        return old?.signatures?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
    }

    private fun certs(pi: PackageInfo): Set<String> {
        if (Build.VERSION.SDK_INT < 28) {
            @Suppress("DEPRECATION")
            return pi.signatures?.map { sha256(it.toByteArray()) }?.toSet().orEmpty()
        }
        val si = pi.signingInfo ?: return emptySet()
        val all = (si.apkContentsSigners.orEmpty().toList() + si.signingCertificateHistory.orEmpty().toList())
        return all.map { sha256(it.toByteArray()) }.toSet()
    }

    fun permissions(ctx: Context, pkg: String): List<String> = runCatching {
        val pi = ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        pi.requestedPermissions?.toList().orEmpty()
    }.getOrElse { emptyList() }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    val model: String get() = if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else "${Build.MANUFACTURER.replaceFirstChar { it.titlecase() }} ${Build.MODEL}"
    val android: String get() = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    val cpu: String get() = Build.SUPPORTED_ABIS.joinToString(", ")

    fun ownVersion(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()

    fun reportUrl(ctx: Context): String? {
        if (Config.PROJECT_URL.isEmpty()) return null
        fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        return "${Config.PROJECT_URL}/issues/new?tv=${q(model)}&android=${q(android)}&cpu=${q(cpu)}&version=${q(ownVersion(ctx))}"
    }

    fun freeBytes(ctx: Context): Long = StatFs(ctx.filesDir.path).availableBytes
    fun totalBytes(ctx: Context): Long = StatFs(ctx.filesDir.path).totalBytes

    fun cacheDir(ctx: Context) = File(ctx.cacheDir, "apks")
    fun sharedCacheDir(ctx: Context): File? = ctx.externalCacheDir?.let { File(it, "apks") }
    private fun cacheDirs(ctx: Context) = listOfNotNull(cacheDir(ctx), sharedCacheDir(ctx))
    fun cacheBytes(ctx: Context): Long = cacheDirs(ctx).sumOf { d -> d.listFiles()?.sumOf { it.length() } ?: 0L }
    fun clearCache(ctx: Context) { cacheDirs(ctx).forEach { d -> d.listFiles()?.forEach { it.delete() } } }
}

object Prefs {
    val accents = listOf(
        Triple(R.string.accent_sage, 0xFF3F6F55, 0xFF7DB592),
        Triple(R.string.accent_red, 0xFFC23B2E, 0xFFE8735F),
        Triple(R.string.accent_ochre, 0xFF9A6412, 0xFFE0A84A),
        Triple(R.string.accent_plum, 0xFF5B4B8A, 0xFFA597E0),
        Triple(R.string.accent_none, 0xFF8E8E93, 0xFFAEAEB2),
        Triple(R.string.accent_emerald, 0xFF0F766E, 0xFF5EEAD4),  // appended: stored indices stay valid
    )
    const val EMERALD = 5
    const val THEME_DARK = 2

    /** Defaults written once: a new install starts Dark + Emerald; an existing install keeps what it showed before. */
    fun firstRunDefaults(freshInstall: Boolean): Pair<Int, Int> = if (freshInstall) EMERALD to THEME_DARK else 0 to 0
    var accent by mutableIntStateOf(0)
        private set

    var autoCheckSelf by mutableStateOf(true)
        private set

    var appSort by mutableIntStateOf(0)
        private set

    fun toggleAutoCheck() {
        autoCheckSelf = !autoCheckSelf
        file.edit().putBoolean("autoCheckSelf", autoCheckSelf).apply()
    }

    fun nextAppSort() {
        appSort = (appSort + 1) % 3
        file.edit().putInt("appSort", appSort).apply()
    }

    val themes = listOf(R.string.theme_match, R.string.theme_light, R.string.theme_dark)
    var theme by mutableIntStateOf(0)
        private set
    var systemDark by mutableStateOf(false)
    val dark: Boolean get() = when (theme) { 1 -> false; 2 -> true; else -> systemDark }
    private lateinit var file: android.content.SharedPreferences

    fun init(ctx: Context) {
        file = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        if (!file.contains("accent") || !file.contains("theme")) {
            val fresh = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime } }.getOrDefault(false)
            val (a, t) = firstRunDefaults(fresh)
            file.edit().apply { if (!file.contains("accent")) putInt("accent", a); if (!file.contains("theme")) putInt("theme", t) }.apply()
        }
        accent = file.getInt("accent", 0).coerceIn(accents.indices)
        theme = file.getInt("theme", 0).coerceIn(themes.indices)
        file.edit().remove("hideStreams").apply()  // obsolete IPTV toggle; IPTV entries are now always rejected
        autoCheckSelf = file.getBoolean("autoCheckSelf", true)
        appSort = file.getInt("appSort", 0).coerceIn(0..2)
        language = file.getInt("language", 0).coerceIn(languages.indices)
    }

    fun nextTheme() {
        theme = (theme + 1) % themes.size
        file.edit().putInt("theme", theme).apply()
    }

    /** Stored by index; "fr" was appended so saved choices keep their meaning. */
    val languages = listOf("", "en", "ar", "fr")

    /** Order shown when cycling: Match TV, English, Français, العربية. */
    val languageOrder = listOf(0, 1, 3, 2)
    var language by mutableIntStateOf(0)
        private set

    fun nextLanguage() {
        language = languageOrder[(languageOrder.indexOf(language) + 1) % languageOrder.size]
        file.edit().putInt("language", language).apply()
        L.use(languages[language])
    }

    fun nextAccent() {
        accent = (accent + 1) % accents.size
        file.edit().putInt("accent", accent).apply()
    }
}
