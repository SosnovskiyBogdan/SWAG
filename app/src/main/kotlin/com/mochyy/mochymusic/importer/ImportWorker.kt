package com.mochyy.mochymusic.importer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.AtomicFile
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.mochyy.mochymusic.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

internal class ImportBackoff : Exception("Каталог не отвечает. Прогресс сохранён. Повторим позже.")

@Serializable
internal data class ImportTicket(val parsed: ParsedImport, val options: ImportOptions, val pending: Boolean)

internal class ImportJournal(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "swag_import.json"))
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized fun read() = runCatching { json.decodeFromString<ImportTicket>(file.readFully().decodeToString()) }.getOrNull()
    @Synchronized fun write(ticket: ImportTicket?) {
        if (ticket == null) { file.delete(); return }
        val payload = json.encodeToString(ticket).encodeToByteArray()
        val out = file.startWrite()
        try {
            out.write(payload)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    fun monitor() {
        WorkManager.getInstance(context).enqueueUniqueWork("swag-import", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<ImportWorker>().setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 45, TimeUnit.SECONDS).build())
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ImportDependencies {
    fun imports(): MusicImportService
    fun resync(): PlaylistResync
}

class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val deps = EntryPointAccessors.fromApplication(ctx, ImportDependencies::class.java)
        val service = deps.imports()
        val periodic = inputData.getBoolean("sync", false)
        if (periodic) {
            if (service.isRunning || service.journal.read()?.pending == true) return@withContext Result.retry()
            if (!deps.resync().startYandex()) return@withContext Result.success()
        } else if (!service.isRunning) {
            val ticket = service.journal.read()?.takeIf { it.pending } ?: return@withContext Result.success()
            if (!service.startImport(ticket.parsed, ticket.options, recovering = true)) return@withContext Result.retry()
        }
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val channel = "swag_import"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channel, "Перенос музыки", NotificationManager.IMPORTANCE_LOW))
        val began = android.os.SystemClock.elapsedRealtime()
        val baseline = service.progress.value.processedTracks
        var previous = ""
        while (service.isRunning) {
            val p = service.progress.value
            val seconds = (android.os.SystemClock.elapsedRealtime() - began) / 1000L
            val count = p.processedTracks - baseline
            val estimate = if (seconds >= 15 && count > 0 && p.totalTracks > p.processedTracks) {
                val minutes = ((p.totalTracks - p.processedTracks) * seconds / count + 59) / 60
                " · ≈ $minutes мин · ${count * 60L / seconds} тр/мин"
            } else ""
            val text = "${p.processedTracks}/${p.totalTracks} · найдено ${p.matchedTracks} · пропуски ${p.unmatched.size}$estimate"
            if (previous != text) {
                val n = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.mochy_notification)
                    .setContentTitle("SWAG · Яндекс Музыка").setContentText(text).setOngoing(true)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { intent ->
                        android.app.PendingIntent.getActivity(ctx,4260,intent,android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                    })
                    .setOnlyAlertOnce(true).setProgress(p.totalTracks, p.processedTracks, p.totalTracks == 0).build()
                try {
                    setForeground(if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4260,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                        else ForegroundInfo(4260,n))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { runCatching { manager.notify(4260,n) } }
                previous = text
            }
            delay(1800L)
        }
        manager.cancel(4260)
        if (!periodic && service.journal.read()?.pending == true && runAttemptCount < 4) Result.retry() else Result.success()
    }

    companion object {
        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) wm.cancelUniqueWork("swag-yandex-sync")
            else wm.enqueueUniquePeriodicWork("swag-yandex-sync", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ImportWorker>(12, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true).build())
                    .setInputData(workDataOf("sync" to true)).build())
        }
    }
}
