package io.github.adrianss31.apphub.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class GitHubAssetDto(
    val id: Long = 0L,
    val name: String = "",
    val url: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubRepoDto(
    @SerialName("full_name") val fullName: String = "",
    val name: String = "",
    val private: Boolean = false,
    val archived: Boolean = false,
    val description: String? = null,
)

data class DiscoveredRepo(
    val repoFullName: String,
    val displayName: String,
    val isPrivate: Boolean,
    val latestTag: String,
    val assetName: String,
)

class GitHubClient {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    // Handles GitHub API asset redirects without leaking Authorization header to S3/CDN
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun fetchLatestRelease(
        repoFullName: String,
        token: String?,
        assetPattern: String = "*.apk",
    ): Result<Pair<GitHubReleaseDto, GitHubAssetDto>> = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder()
                .url("https://api.github.com/repos/$repoFullName/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AppHub-Android")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }

            apiClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val hint = when (resp.code) {
                        404 -> "Release non trovata (o repo privato senza token)"
                        401, 403 -> "Accesso negato o rate-limit GitHub (${resp.code})"
                        else -> "Errore GitHub HTTP ${resp.code}"
                    }
                    throw IOException(hint)
                }
                val body = resp.body?.string().orEmpty()
                val release = json.decodeFromString(GitHubReleaseDto.serializer(), body)
                val apk = selectApkAsset(release.assets, assetPattern)
                    ?: throw IOException("Nessun file .apk nella release ${release.tagName}")
                release to apk
            }
        }
    }

    suspend fun verifyToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/user")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "AppHub-Android")
                .build()
            apiClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Token non valido (HTTP ${resp.code})")
                val body = resp.body?.string().orEmpty()
                val match = Regex("\"login\"\\s*:\\s*\"([^\"]+)\"").find(body)
                match?.groupValues?.getOrNull(1) ?: "OK"
            }
        }
    }

    suspend fun discoverApkRepos(username: String, token: String?): Result<List<DiscoveredRepo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = if (!token.isNullOrBlank()) {
                    "https://api.github.com/user/repos?per_page=100&affiliation=owner&sort=updated"
                } else {
                    "https://api.github.com/users/$username/repos?per_page=100&sort=updated"
                }
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "AppHub-Android")
                if (!token.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }

                val repos = apiClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Errore lista repo HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    json.decodeFromString<List<GitHubRepoDto>>(body)
                }

                val discovered = mutableListOf<DiscoveredRepo>()
                for (repo in repos.filter { !it.archived }) {
                    val rel = fetchLatestRelease(repo.fullName, token).getOrNull() ?: continue
                    discovered += DiscoveredRepo(
                        repoFullName = repo.fullName,
                        displayName = repo.name.replace('-', ' ').replaceFirstChar { it.uppercase() },
                        isPrivate = repo.private,
                        latestTag = rel.first.tagName,
                        assetName = rel.second.name,
                    )
                }
                discovered
            }
        }

    suspend fun downloadApk(
        assetApiUrl: String?,
        browserUrl: String?,
        isPrivate: Boolean,
        token: String?,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            destFile.parentFile?.mkdirs()
            val tmp = File(destFile.parentFile, "${destFile.name}.part")
            tmp.delete()

            val useApiAuth = !token.isNullOrBlank() && !assetApiUrl.isNullOrBlank()
            if (isPrivate && token.isNullOrBlank()) {
                throw IOException("Repo privato: configura un GitHub Token (PAT) nelle Impostazioni")
            }

            var currentUrl = if (useApiAuth) assetApiUrl!! else browserUrl
                ?: throw IOException("URL download APK mancante")

            var sendAuth = useApiAuth
            var redirects = 0
            while (true) {
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", "AppHub-Android")
                if (sendAuth) {
                    reqBuilder.header("Authorization", "Bearer $token")
                    reqBuilder.header("Accept", "application/octet-stream")
                } else {
                    reqBuilder.header("Accept", "application/octet-stream")
                }

                val resp = downloadClient.newCall(reqBuilder.build()).execute()
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    val location = resp.header("Location")
                    resp.close()
                    if (location.isNullOrBlank() || redirects >= 5) {
                        throw IOException("Redirect non valido durante il download")
                    }
                    // Strip Authorization when redirected off api.github.com (e.g. AWS S3 signed URL)
                    sendAuth = false
                    currentUrl = location
                    redirects++
                    continue
                }

                resp.use { finalResp ->
                    if (!finalResp.isSuccessful) {
                        throw IOException("Download fallito (HTTP ${finalResp.code})")
                    }
                    val body = finalResp.body ?: throw IOException("Corpo risposta vuoto")
                    val total = body.contentLength()
                    var readTotal = 0L
                    val buffer = ByteArray(16 * 1024)
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { out ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                readTotal += read
                                onProgress(readTotal, total)
                            }
                            out.fd.sync()
                        }
                    }
                }
                break
            }

            if (destFile.exists()) destFile.delete()
            if (!tmp.renameTo(destFile)) {
                tmp.copyTo(destFile, overwrite = true)
                tmp.delete()
            }
            destFile
        }
    }

    private fun selectApkAsset(assets: List<GitHubAssetDto>, pattern: String): GitHubAssetDto? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        if (pattern == "*.apk" || pattern.isBlank()) return apks.first()
        val regex = Regex(
            "^" + Regex.escape(pattern).replace("\\*", ".*") + "$",
            RegexOption.IGNORE_CASE,
        )
        return apks.firstOrNull { regex.matches(it.name) } ?: apks.first()
    }
}
