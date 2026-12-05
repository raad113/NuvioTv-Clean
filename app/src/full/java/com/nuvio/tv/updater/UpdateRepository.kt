package com.nuvio.tv.updater

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.GitHubReleaseApi
import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto
import com.nuvio.tv.updater.model.AppUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

internal class NoEligibleUpdateException(channel: UpdateChannel) :
    IllegalStateException("No compatible APK release found for ${channel.storedValue} channel")

@Singleton
class UpdateRepository @Inject constructor(
    private val gitHubReleaseApi: GitHubReleaseApi,
    private val okHttpClient: OkHttpClient
) {

    suspend fun getLatestUpdate(channel: UpdateChannel): Result<AppUpdate> {
        return runCatching {
            val owner = BuildConfig.GITHUB_OWNER
            val repo = BuildConfig.GITHUB_REPO

            val releases = if (BuildConfig.AUTOSYNC_FORK) {
                // AutoSync uses upstream-version + an independent revision
                // (for example 1.0.0-autosync.2), so inspect the release list
                // rather than relying on GitHub's single "latest" pointer.
                val response = gitHubReleaseApi.getReleases(owner = owner, repo = repo)
                if (!response.isSuccessful) {
                    error("GitHub API error: ${response.code()}")
                }
                response.body() ?: error("Empty GitHub release response")
            } else {
                when (channel) {
                    UpdateChannel.STABLE -> {
                        val response = gitHubReleaseApi.getLatestRelease(owner = owner, repo = repo)
                        if (isRateLimited(response)) {
                            webLatestStable(owner, repo)
                        } else {
                            if (!response.isSuccessful) {
                                error("GitHub API error: ${response.code()}")
                            }
                            listOf(response.body() ?: error("Empty GitHub release response"))
                        }
                    }
                    UpdateChannel.BETA, UpdateChannel.TESTER -> {
                        val response = gitHubReleaseApi.getReleases(owner = owner, repo = repo)
                        if (isRateLimited(response)) {
                            webRecentReleases(owner, repo)
                        } else {
                            if (!response.isSuccessful) {
                                error("GitHub API error: ${response.code()}")
                            }
                            response.body() ?: error("Empty GitHub release response")
                        }
                    }
                }
            }

            val releaseWithAsset = ReleaseSelector
                .eligibleReleases(
                    releases = releases,
                    channel = channel,
                    canonicalAutoSyncOnly = BuildConfig.AUTOSYNC_FORK
                )
                .firstNotNullOfOrNull { release ->
                    AbiSelector.chooseBestApkAsset(release.assets)?.let { asset ->
                        release to asset
                    }
                }
                ?: throw NoEligibleUpdateException(channel)
            val (dto, asset) = releaseWithAsset

            val tag = dto.tagName?.takeIf { it.isNotBlank() }
                ?: dto.name?.takeIf { it.isNotBlank() }
                ?: error("Release has no tag/name")

            AppUpdate(
                tag = tag,
                title = dto.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = dto.body.orEmpty(),
                releaseUrl = dto.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size,
                publishedAt = dto.publishedAt,
                prerelease = dto.prerelease
            )
        }
    }

    // NuvioTv-Clean: GitHub's API allows 60 requests an hour per home connection, and
    // several devices (or many checks) used them up: "GitHub API error: 403". Then the
    // release is read from github.com's own pages, which have no such limit. The APK
    // names are fixed by the build (NuvioTv-Clean-<build>-<abi>.apk).
    private fun isRateLimited(response: Response<*>): Boolean =
        response.code() == 403 || response.code() == 429

    private suspend fun webLatestStable(owner: String, repo: String): List<GitHubReleaseDto> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url("https://github.com/$owner/$repo/releases/latest").build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("GitHub error: ${response.code}")
                val tag = response.request.url.pathSegments
                    .dropWhile { it != "tag" }.drop(1).firstOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: error("No stable release found")
                listOf(webRelease(owner, repo, tag, prerelease = false))
            }
        }

    private suspend fun webRecentReleases(owner: String, repo: String): List<GitHubReleaseDto> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url("https://github.com/$owner/$repo/releases.atom").build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("GitHub error: ${response.code}")
                val feed = response.body?.string().orEmpty()
                val tags = Regex("""Repository/\d+/([^<\s]+)</id>""").findAll(feed)
                    .map { it.groupValues[1] }
                    .plus(Regex("""/releases/tag/([^"<\s]+)""").findAll(feed).map { it.groupValues[1] })
                    .distinct()
                    .take(10)
                    .toList()
                if (tags.isEmpty()) error("No releases found")
                tags.map { webRelease(owner, repo, it, prerelease = true) }
            }
        }

    private fun webRelease(owner: String, repo: String, tag: String, prerelease: Boolean): GitHubReleaseDto {
        val build = tag.substringAfterLast('.')
        val assets = listOf("arm64", "arm32", "any").map { alias ->
            val name = "NuvioTv-Clean-$build-$alias.apk"
            GitHubAssetDto(
                name = name,
                browserDownloadUrl = "https://github.com/$owner/$repo/releases/download/$tag/$name"
            )
        }
        return GitHubReleaseDto(
            tagName = tag,
            name = tag,
            prerelease = prerelease,
            htmlUrl = "https://github.com/$owner/$repo/releases/tag/$tag",
            assets = assets
        )
    }
}
