package com.strictfocus

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val url: String, val size: Long, val notes: String)

enum class UpdateStatus { Idle, Checking, Current, Available, Downloading, Installing }

data class UpdateState(
    val status: UpdateStatus = UpdateStatus.Idle,
    val release: Release? = null,
    /** 0 to 100, or -1 while the size is unknown. */
    val percent: Int = 0,
    val error: String? = null,
    /** True while the popup is shown. */
    val offer: Boolean = false
)

/**
 * Finds a newer StrictFocus among its GitHub releases and hands it to Android's installer. Only
 * GitHub is contacted, and a file is only installed if it is StrictFocus, newer, and signed with
 * the same key as this copy. Running blocks go on after an update (BootReceiver).
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/shrisudhan04/AppLock/releases/latest"
    private const val CHECK_EVERY = 12 * 3_600_000L
    private const val MAX_BYTES = 100L * 1024 * 1024
    private const val MAX_REDIRECTS = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val current = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = current

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_updates", Context.MODE_PRIVATE)

    fun installedVersion(context: Context): String = self(context).versionName.orEmpty()

    /** When StrictFocus opens: at most twice a day, and silent unless there is something new. */
    fun checkQuietly(context: Context) {
        val since = System.currentTimeMillis() - prefs(context).getLong("checked_at", 0L)
        if (since !in 0 until CHECK_EVERY) check(context, quiet = true)
    }

    fun check(context: Context, quiet: Boolean = false) {
        val app = context.applicationContext
        if (current.value.status in setOf(UpdateStatus.Checking, UpdateStatus.Downloading)) return
        current.update { it.copy(status = UpdateStatus.Checking, error = null) }
        scope.launch {
            try {
                val release = withContext(Dispatchers.IO) { latest() }
                prefs(app).edit().putLong("checked_at", System.currentTimeMillis()).apply()
                val newer = release != null && isNewer(release.version, installedVersion(app))
                if (!newer) withContext(Dispatchers.IO) { folder(app).deleteRecursively() }
                val skipped = prefs(app).getString("skipped", null) == release?.version
                current.value = UpdateState(
                    status = if (newer) UpdateStatus.Available else UpdateStatus.Current,
                    release = release.takeIf { newer },
                    offer = newer && !(quiet && skipped)
                )
            } catch (error: Exception) {
                current.value = UpdateState(error = if (quiet) null else "Couldn't check for updates. Are you online?")
            }
        }
    }

    fun show() = current.update { it.copy(offer = it.release != null) }

    /** Not offered again by itself for this version; the menu still shows it. */
    fun later(context: Context) {
        current.value.release?.let { prefs(context).edit().putString("skipped", it.version).apply() }
        current.update { it.copy(offer = false, error = null) }
    }

    /** Back from Android's installer without updating: an update would have restarted the app. */
    fun resumed() = current.update {
        if (it.status == UpdateStatus.Installing) it.copy(status = UpdateStatus.Available) else it
    }

    fun install(context: Context) {
        val release = current.value.release ?: return
        if (current.value.status == UpdateStatus.Downloading) return
        val app = context.applicationContext
        current.update { it.copy(status = UpdateStatus.Downloading, percent = 0, error = null) }
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { download(app, release.url).also { verify(app, it) } }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
                app.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                current.update { it.copy(status = UpdateStatus.Installing) }
            } catch (error: Exception) {
                val message = (error as? UpdateException)?.message ?: "The update couldn't be downloaded. Try again."
                current.update { it.copy(status = UpdateStatus.Available, error = message) }
            }
        }
    }

    private class UpdateException(message: String) : IOException(message)

    private fun folder(context: Context) = File(context.cacheDir, "updates")

    private fun latest(): Release? {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "StrictFocus")
            if (connection.responseCode == 404) return null // nothing published yet
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}.")
            return readRelease(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun download(context: Context, address: String): File {
        val folder = folder(context)
        folder.deleteRecursively()
        if (!folder.mkdirs()) throw UpdateException("There's no room to download the update.")
        val apk = File(folder, "StrictFocus-update.apk")

        var next = address
        for (hop in 0..MAX_REDIRECTS) {
            if (!isGitHub(next)) throw UpdateException("The update link led somewhere other than GitHub.")
            val connection = URL(next).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location") ?: throw IOException("No address to follow.")
                    next = URL(URL(next), location).toString()
                    continue
                }
                if (status != 200) throw UpdateException("GitHub answered $status for the update.")
                save(connection, apk)
                return apk
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateException("The update link led to too many other pages.")
    }

    private fun save(connection: HttpURLConnection, apk: File) {
        val total = connection.contentLengthLong
        connection.inputStream.use { input ->
            apk.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    done += read
                    if (done > MAX_BYTES) throw UpdateException("The update is too large.")
                    output.write(buffer, 0, read)
                    val percent = if (total > 0) (done * 100 / total).toInt() else -1
                    if (percent != current.value.percent) current.update { it.copy(percent = percent) }
                }
            }
        }
    }

    private fun verify(context: Context, apk: File) {
        val update = context.packageManager.getPackageArchiveInfo(apk.path, signingFlags())
            ?: throw UpdateException("The download isn't a valid app. Try again.")
        val own = self(context)
        if (update.packageName != own.packageName) throw UpdateException("The download isn't StrictFocus.")
        if (PackageInfoCompat.getLongVersionCode(update) <= PackageInfoCompat.getLongVersionCode(own)) {
            throw UpdateException("You already have this version or a newer one.")
        }
        val theirs = signers(update)
        val ours = signers(own)
        // Some Android versions don't report a file's signer; the installer checks it then.
        if (!theirs.isNullOrEmpty() && !ours.isNullOrEmpty() && theirs.toSet() != ours.toSet()) {
            throw UpdateException("This update isn't signed by StrictFocus's key, so it wasn't installed.")
        }
    }

    private fun self(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, signingFlags())

    @Suppress("DEPRECATION")
    private fun signingFlags() =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): List<Signature>? =
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.toList() else info.signatures?.toList()
}

/** GitHub serves release files from github.com and redirects to its download hosts. */
internal fun isGitHub(address: String): Boolean {
    val url = runCatching { URL(address) }.getOrNull() ?: return false
    return url.protocol == "https" && (url.host == "github.com" || url.host.endsWith(".githubusercontent.com"))
}

/** Reads GitHub's answer about a release; null when it has no app file. */
internal fun readRelease(json: String): Release? {
    val release = JSONObject(json)
    val assets = release.optJSONArray("assets") ?: return null
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
    return Release(
        version = release.getString("tag_name").removePrefix("v"),
        url = apk.getString("browser_download_url"),
        size = apk.optLong("size"),
        notes = if (release.isNull("body")) "" else release.optString("body").replace("\r\n", "\n").trim()
    )
}

/** Compares versions such as 1.10.0 and 1.9.2 number by number. */
internal fun isNewer(version: String, than: String): Boolean {
    fun parts(text: String) = text.split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    val a = parts(version)
    val b = parts(than)
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (difference != 0) return difference > 0
    }
    return false
}
