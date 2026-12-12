package com.resu.sumo.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WorkLogStorage(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("sumo_work_log_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_WORKER_NAME = "key_worker_name"
        private const val KEY_ACTIVE_ENTRIES = "key_active_entries"
        private const val KEY_ACTIVE_PERIOD = "key_active_period"
        private const val KEY_HISTORY_WEEKS = "key_history_weeks"
        private const val KEY_CLOCK_IN_TIMESTAMP = "key_clock_in_timestamp"
        private const val KEY_CLOCK_IN_LOCATION = "key_clock_in_location"
    }

    fun getAppDedicatedBackupsDir(): File {
        val dir = File(context.getExternalFilesDir(null), "Backups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun saveWorkerName(name: String) {
        prefs.edit().putString(KEY_WORKER_NAME, name).apply()
    }

    fun getWorkerName(): String {
        return prefs.getString(KEY_WORKER_NAME, "") ?: ""
    }

    fun saveActiveClockIn(timestamp: Long, location: String) {
        prefs.edit()
            .putLong(KEY_CLOCK_IN_TIMESTAMP, timestamp)
            .putString(KEY_CLOCK_IN_LOCATION, location)
            .apply()
    }

    fun clearActiveClockIn() {
        prefs.edit()
            .remove(KEY_CLOCK_IN_TIMESTAMP)
            .remove(KEY_CLOCK_IN_LOCATION)
            .apply()
    }

    fun getActiveClockInTimestamp(): Long {
        return prefs.getLong(KEY_CLOCK_IN_TIMESTAMP, 0L)
    }

    fun getActiveClockInLocation(): String {
        return prefs.getString(KEY_CLOCK_IN_LOCATION, "") ?: ""
    }

    fun saveActivePeriod(period: String) {
        prefs.edit().putString(KEY_ACTIVE_PERIOD, period).apply()
    }

    fun getActivePeriod(): String {
        return prefs.getString(KEY_ACTIVE_PERIOD, "") ?: ""
    }

    fun saveActiveEntries(entries: List<WorkEntry>) {
        val sorted = entries.sortedBy { it.timestamp }
        val array = JSONArray()
        sorted.forEach { entry ->
            array.put(entryToJson(entry))
        }
        prefs.edit().putString(KEY_ACTIVE_ENTRIES, array.toString()).apply()
    }

    fun getActiveEntries(): List<WorkEntry> {
        val jsonStr = prefs.getString(KEY_ACTIVE_ENTRIES, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonStr)
            val list = mutableListOf<WorkEntry>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(jsonToEntry(obj))
            }
            list.sortedBy { it.timestamp }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveWeekToHistory(week: WeeklyLog) {
        val history = getHistoryWeeks().toMutableList()
        val index = history.indexOfFirst { it.id == week.id }
        if (index >= 0) {
            history[index] = week
        } else {
            history.add(0, week)
        }

        val array = JSONArray()
        history.forEach { w ->
            array.put(weeklyLogToJson(w))
        }
        prefs.edit().putString(KEY_HISTORY_WEEKS, array.toString()).apply()
    }

    fun getHistoryWeeks(): List<WeeklyLog> {
        val jsonStr = prefs.getString(KEY_HISTORY_WEEKS, null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonStr)
            val list = mutableListOf<WeeklyLog>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(jsonToWeeklyLog(obj))
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun deleteWeekFromHistory(weekId: String) {
        val history = getHistoryWeeks().filterNot { it.id == weekId }
        val array = JSONArray()
        history.forEach { w ->
            array.put(weeklyLogToJson(w))
        }
        prefs.edit().putString(KEY_HISTORY_WEEKS, array.toString()).apply()
    }

    fun exportBackupToDownloads(): File? {
        var lastCreatedFile: File? = null
        try {
            val workerName = getWorkerName().ifEmpty { "Trabajador" }
            val sanitizedWorker = workerName.replace(" ", "_").replace("[^a-zA-Z0-9_]".toRegex(), "")

            val backupObj = JSONObject().apply {
                put("workerName", getWorkerName())
                put("activePeriod", getActivePeriod())
                put("activeEntries", JSONArray().apply {
                    getActiveEntries().forEach { put(entryToJson(it)) }
                })
                put("historyWeeks", JSONArray().apply {
                    getHistoryWeeks().forEach { put(weeklyLogToJson(it)) }
                })
            }

            val jsonContent = backupObj.toString(2)
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            val uniqueFileName = "Sumo_Backup_${sanitizedWorker}_$timestamp.json"

            // Save in App Dedicated Storage Directory (Android/data/com.resu.sumo/files/Backups/)
            try {
                val bDir = getAppDedicatedBackupsDir()
                val appMainFile = File(bDir, "Sumo_WorkLog_Backup.json")
                val appTimeFile = File(bDir, uniqueFileName)
                FileOutputStream(appMainFile).use { it.write(jsonContent.toByteArray()) }
                FileOutputStream(appTimeFile).use { it.write(jsonContent.toByteArray()) }
                lastCreatedFile = appMainFile
            } catch (e: Exception) {
                Log.e("SumoStorage", "App dedicated backups dir failed", e)
            }

            // Also copy to Downloads folder for external accessibility
            try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val sumoDownloadDir = File(downloadsDir, "Sumo_WorkLog/Backups")
                if (!sumoDownloadDir.exists()) sumoDownloadDir.mkdirs()

                val timeBackupFile = File(sumoDownloadDir, uniqueFileName)
                val mainBackupFile = File(sumoDownloadDir, "Sumo_WorkLog_Backup.json")

                FileOutputStream(timeBackupFile).use { it.write(jsonContent.toByteArray()) }
                FileOutputStream(mainBackupFile).use { it.write(jsonContent.toByteArray()) }

                if (lastCreatedFile == null) lastCreatedFile = mainBackupFile
            } catch (e: Exception) {
                Log.e("SumoStorage", "Downloads dir backup failed", e)
            }

        } catch (e: Exception) {
            Log.e("SumoStorage", "Global backup error", e)
        }

        return lastCreatedFile
    }

    fun restoreBackupFromDownloads(): Boolean {
        return try {
            val candidateFiles = mutableListOf<File>()

            // 1. App Dedicated Backups Directory
            getAppDedicatedBackupsDir().listFiles()?.filter { it.extension.equals("json", ignoreCase = true) }?.let { candidateFiles.addAll(it) }

            context.getExternalFilesDir(null)?.listFiles()?.filter { it.extension.equals("json", ignoreCase = true) }?.let { candidateFiles.addAll(it) }

            // 2. Public Downloads directory
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val sumoDownloadDir = File(downloadsDir, "Sumo_WorkLog/Backups")
            sumoDownloadDir.listFiles()?.filter { it.extension.equals("json", ignoreCase = true) }?.let { candidateFiles.addAll(it) }
            downloadsDir.listFiles()?.filter { it.extension.equals("json", ignoreCase = true) }?.let { candidateFiles.addAll(it) }

            val targetFile = candidateFiles.filter {
                try {
                    val content = it.readText()
                    content.contains("workerName") || content.contains("activeEntries") || content.contains("historyWeeks") || content.contains("entries")
                } catch (ex: Exception) { false }
            }.maxByOrNull { it.lastModified() } ?: return false

            val jsonStr = targetFile.readText()
            val backupObj = JSONObject(jsonStr)

            val worker = backupObj.optString("workerName", "")
            if (worker.isNotEmpty()) prefs.edit().putString(KEY_WORKER_NAME, worker).apply()

            val period = backupObj.optString("activePeriod", "")
            if (period.isNotEmpty()) prefs.edit().putString(KEY_ACTIVE_PERIOD, period).apply()

            val activeArr = backupObj.optJSONArray("activeEntries")
            val activeList = mutableListOf<WorkEntry>()
            if (activeArr != null) {
                for (i in 0 until activeArr.length()) {
                    activeList.add(jsonToEntry(activeArr.getJSONObject(i)))
                }
            }

            val historyArr = backupObj.optJSONArray("historyWeeks")
            val historyList = mutableListOf<WeeklyLog>()
            if (historyArr != null) {
                for (i in 0 until historyArr.length()) {
                    historyList.add(jsonToWeeklyLog(historyArr.getJSONObject(i)))
                }
                val array = JSONArray()
                historyList.forEach { array.put(weeklyLogToJson(it)) }
                prefs.edit().putString(KEY_HISTORY_WEEKS, array.toString()).apply()
            }

            // If activeList is empty but historyList has saved weeks, populate active entries from the latest saved week!
            if (activeList.isEmpty() && historyList.isNotEmpty() && historyList.first().entries.isNotEmpty()) {
                val latestWeek = historyList.first()
                activeList.addAll(latestWeek.entries)
                if (latestWeek.workerName.isNotEmpty()) prefs.edit().putString(KEY_WORKER_NAME, latestWeek.workerName).apply()
                if (latestWeek.periodTitle.isNotEmpty()) prefs.edit().putString(KEY_ACTIVE_PERIOD, latestWeek.periodTitle).apply()
            }

            saveActiveEntries(activeList)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun restoreBackupFromUri(context: Context, uri: Uri): Boolean {
        return try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return false
            val jsonStr = inputStream.bufferedReader().use { it.readText() }
            val backupObj = JSONObject(jsonStr)

            val worker = backupObj.optString("workerName", "")
            if (worker.isNotEmpty()) prefs.edit().putString(KEY_WORKER_NAME, worker).apply()

            val period = backupObj.optString("activePeriod", "")
            if (period.isNotEmpty()) prefs.edit().putString(KEY_ACTIVE_PERIOD, period).apply()

            val activeArr = backupObj.optJSONArray("activeEntries")
            val activeList = mutableListOf<WorkEntry>()
            if (activeArr != null) {
                for (i in 0 until activeArr.length()) {
                    activeList.add(jsonToEntry(activeArr.getJSONObject(i)))
                }
            }

            val historyArr = backupObj.optJSONArray("historyWeeks")
            val historyList = mutableListOf<WeeklyLog>()
            if (historyArr != null) {
                for (i in 0 until historyArr.length()) {
                    historyList.add(jsonToWeeklyLog(historyArr.getJSONObject(i)))
                }
                val array = JSONArray()
                historyList.forEach { array.put(weeklyLogToJson(it)) }
                prefs.edit().putString(KEY_HISTORY_WEEKS, array.toString()).apply()
            }

            if (activeList.isEmpty() && historyList.isNotEmpty() && historyList.first().entries.isNotEmpty()) {
                val latestWeek = historyList.first()
                activeList.addAll(latestWeek.entries)
                if (latestWeek.workerName.isNotEmpty()) prefs.edit().putString(KEY_WORKER_NAME, latestWeek.workerName).apply()
                if (latestWeek.periodTitle.isNotEmpty()) prefs.edit().putString(KEY_ACTIVE_PERIOD, latestWeek.periodTitle).apply()
            }

            saveActiveEntries(activeList)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun entryToJson(entry: WorkEntry): JSONObject {
        return JSONObject().apply {
            put("id", entry.id)
            put("weekId", entry.weekId)
            put("timestamp", entry.timestamp)
            put("dateDisplay", entry.dateDisplay)
            put("location", entry.location)
            put("clockInTime", entry.clockInTime)
            put("clockOutTime", entry.clockOutTime)
            put("hadLunch", entry.hadLunch)
            put("lunchMinutes", entry.lunchMinutes)
            put("description", entry.description)
            entry.grossMinutesOverride?.let { put("grossMinutesOverride", it) }
        }
    }

    private fun jsonToEntry(obj: JSONObject): WorkEntry {
        return WorkEntry(
            id = obj.optString("id"),
            weekId = obj.optString("weekId"),
            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
            dateDisplay = obj.optString("dateDisplay"),
            location = obj.optString("location"),
            clockInTime = obj.optString("clockInTime"),
            clockOutTime = obj.optString("clockOutTime"),
            hadLunch = obj.optBoolean("hadLunch", true),
            lunchMinutes = obj.optInt("lunchMinutes", 30),
            description = obj.optString("description"),
            grossMinutesOverride = if (obj.has("grossMinutesOverride")) obj.getInt("grossMinutesOverride") else null
        )
    }

    private fun weeklyLogToJson(week: WeeklyLog): JSONObject {
        val entriesArray = JSONArray()
        week.entries.sortedBy { it.timestamp }.forEach {
            entriesArray.put(entryToJson(it))
        }
        return JSONObject().apply {
            put("id", week.id)
            put("workerName", week.workerName)
            put("periodTitle", week.periodTitle)
            put("createdTimestamp", week.createdTimestamp)
            put("isCompleted", week.isCompleted)
            put("entries", entriesArray)
        }
    }

    private fun jsonToWeeklyLog(obj: JSONObject): WeeklyLog {
        val entriesArray = obj.optJSONArray("entries") ?: JSONArray()
        val entriesList = mutableListOf<WorkEntry>()
        for (i in 0 until entriesArray.length()) {
            entriesList.add(jsonToEntry(entriesArray.getJSONObject(i)))
        }
        return WeeklyLog(
            id = obj.optString("id"),
            workerName = obj.optString("workerName"),
            periodTitle = obj.optString("periodTitle"),
            createdTimestamp = obj.optLong("createdTimestamp"),
            entries = entriesList.sortedBy { it.timestamp },
            isCompleted = obj.optBoolean("isCompleted")
        )
    }
}
