package com.gavrovis.navyhod

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Проверка и загрузка обновления с GitHub Releases.
 *
 * Последний релиз репозитория запрашивается через GitHub API; для обновления
 * нужен APK-ассет релиза. Все сетевые ошибки — в null/исключение вызывающего,
 * интерфейс их показывает только при загрузке, проверка молчаливая.
 */
object UpdateChecker {

    data class Release(
        val version: String,
        val body: String,
        val apkUrl: String,
        val apkName: String,
    )

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/Gavabkv/NaVyhod/releases/latest"
    private const val USER_AGENT = "NaVyhod-Android"

    /** Не чаще раза в сутки при открытии приложения. */
    const val CHECK_INTERVAL_MS: Long = 24L * 60 * 60 * 1000

    fun currentVersion(context: Context): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.0.0"

    fun currentVersionCode(context: Context): Int =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        }.getOrDefault(0)

    /** Сравнение версий вида 1.1.1 / v1.2: по числовым сегментам, недостающие — нули. */
    fun compareVersions(remote: String, current: String): Int {
        val left = normalize(remote)
        val right = normalize(current)
        val length = maxOf(left.size, right.size)
        for (i in 0 until length) {
            val diff = (left.getOrElse(i) { 0 } - right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    /**
     * Автообновление предлагается только при росте старшей или средней
     * компоненты версии (X.Y.Z): выпуск, отличающийся лишь третьей
     * компонентой (например, 1.2.1 → 1.2.2), автоматически не предлагается.
     */
    fun isNewer(remote: String, current: String): Boolean {
        val remoteParts = normalize(remote)
        val currentParts = normalize(current)
        val remoteMajor = remoteParts.getOrElse(0) { 0 }
        val currentMajor = currentParts.getOrElse(0) { 0 }
        if (remoteMajor != currentMajor) return remoteMajor > currentMajor
        return remoteParts.getOrElse(1) { 0 } > currentParts.getOrElse(1) { 0 }
    }

    private fun normalize(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '+', '_')
            .map { segment -> segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** Первый ассет с расширением .apk в списке (имя → URL). */
    fun pickApkAsset(assets: List<Pair<String, String>>): Pair<String, String>? =
        assets.firstOrNull { (name, _) -> name.lowercase().endsWith(".apk") }

    suspend fun fetchLatestRelease(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                val json = JSONObject(connection.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name").trim()
                val assets = json.optJSONArray("assets") ?: return@runCatching null
                val pairs = (0 until assets.length()).mapNotNull { index ->
                    val asset = assets.optJSONObject(index) ?: return@mapNotNull null
                    val name = asset.optString("name").trim()
                    val url = asset.optString("browser_download_url").trim()
                    if (name.isEmpty() || url.isEmpty()) null else name to url
                }
                val (apkName, apkUrl) = pickApkAsset(pairs) ?: return@runCatching null
                Release(
                    version = tag.removePrefix("v").removePrefix("V"),
                    body = json.optString("body").trim(),
                    apkUrl = apkUrl,
                    apkName = apkName,
                )
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    /**
     * Скачивает APK во внутренний кэш (каталог updates/, раздаётся установщику
     * через FileProvider). [onProgress] — доля 0..1 или null, если размер неизвестен.
     */
    suspend fun downloadApk(
        context: Context,
        release: Release,
        onProgress: (Float?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = File(release.apkName).name.ifBlank { "update.apk" }
        val target = File(dir, safeName)
        target.delete()
        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            var downloaded = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(if (total > 0) downloaded.toFloat() / total else null)
                    }
                }
            }
            if (target.length() == 0L || (total > 0 && downloaded != total)) {
                target.delete()
                throw IOException("incomplete download: $downloaded/$total")
            }
            target
        } finally {
            connection.disconnect()
        }
    }
}
