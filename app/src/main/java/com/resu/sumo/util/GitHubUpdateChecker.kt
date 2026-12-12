package com.resu.sumo.util

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GitHubReleaseInfo(
    val tagName: String,
    val downloadUrl: String,
    val releaseNotes: String,
    val isUpdateAvailable: Boolean
)

object GitHubUpdateChecker {

    // Official GitHub API endpoint for Sumo Work Log App releases (Fetches ALL releases including pre-releases!)
    private const val GITHUB_REPO_URL = "https://api.github.com/repos/Yeremi804/Sumo-Work-Log-App/releases"
    const val CURRENT_APP_VERSION = "1.0.0"

    suspend fun checkForUpdates(): GitHubReleaseInfo? {
        return withContext(Dispatchers.IO) {
            try {
                val url = URL(GITHUB_REPO_URL)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
                connection.setRequestProperty("User-Agent", "SumoApp-Android")
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                val code = connection.responseCode
                Log.i("SumoUpdate", "HTTP Response Code: $code")

                if (code == 200) {
                    val stream = connection.inputStream
                    val jsonText = stream.bufferedReader().use { it.readText() }
                    val jsonArray = JSONArray(jsonText)
                    if (jsonArray.length() == 0) return@withContext null

                    val json = jsonArray.getJSONObject(0) // Newest release on GitHub!

                    val rawTag = json.optString("tag_name", "1.0.0")
                    val tagName = rawTag.replace("(?i)^v".toRegex(), "").trim()
                    val cleanVersion = tagName.replace("(?i)-.*$".toRegex(), "").trim() // Strips -alpha, -beta
                    val releaseNotes = json.optString("body", "Nuevas mejoras y correcciones")

                    var downloadUrl = json.optString("html_url", "https://github.com/Yeremi804/Sumo-Work-Log-App/releases")
                    val assets = json.optJSONArray("assets")
                    if (assets != null && assets.length() > 0) {
                        val firstAsset = assets.getJSONObject(0)
                        downloadUrl = firstAsset.optString("browser_download_url", downloadUrl)
                    }

                    val isUpdate = isVersionHigher(cleanVersion, CURRENT_APP_VERSION)
                    Log.i("SumoUpdate", "Found Release: $rawTag (Clean: $cleanVersion), Current: $CURRENT_APP_VERSION, IsUpdate: $isUpdate")

                    GitHubReleaseInfo(
                        tagName = rawTag,
                        downloadUrl = downloadUrl,
                        releaseNotes = releaseNotes,
                        isUpdateAvailable = isUpdate
                    )
                } else {
                    Log.e("SumoUpdate", "Error response code: $code")
                    null
                }
            } catch (e: Exception) {
                Log.e("SumoUpdate", "Exception checking update: ${e.message}", e)
                null
            }
        }
    }

    private fun isVersionHigher(latest: String, current: String): Boolean {
        return try {
            val latestParts = latest.split(".").map { it.toIntOrNull() ?: 0 }
            val currentParts = current.split(".").map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(latestParts.size, currentParts.size)

            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            false
        } catch (e: Exception) {
            false
        }
    }
}
