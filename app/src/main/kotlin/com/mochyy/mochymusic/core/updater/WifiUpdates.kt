package com.mochyy.mochymusic.core.updater

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class WifiUpdates(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!enabled(app)) return Result.success()
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java) ?: return Result.success()
        if (cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) != true)
            return Result.success()
        val release = getLatestRelease(UpdateChannel.Release, true).getOrNull() ?: return Result.success()
        if (!enabled(app) || !isNewerThanInstalled(release.version) || release.sha256.isNullOrEmpty() ||
            release.apkSizeBytes !in 1..ApkVerifier.MaxApkBytes || app.cacheDir.usableSpace < 3 * release.apkSizeBytes)
            return Result.success()
        val result = downloadApk(app,release) {
            if (isStopped) throw kotlinx.coroutines.CancellationException()
        }
        return if (result.isFailure && runAttemptCount < 2) Result.retry() else Result.success()
    }
    companion object {
        private const val key = "swag_wifi_updates"
        fun enabled(context: Context) = context.getSharedPreferences(key,0).getBoolean(key,false)
        fun set(context: Context, value: Boolean) {
            context.getSharedPreferences(key,0).edit().putBoolean(key,value).apply()
            val wm = WorkManager.getInstance(context)
            if (!value) { wm.cancelUniqueWork(key); return }
            val request = PeriodicWorkRequestBuilder<WifiUpdates>(12,TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()).build()
            wm.enqueueUniquePeriodicWork(key,ExistingPeriodicWorkPolicy.KEEP,request)
        }
    }
}
