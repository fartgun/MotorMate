package uk.motormate.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import uk.motormate.app.MainActivity
import uk.motormate.app.R
import uk.motormate.app.backup.Backup
import uk.motormate.app.data.Garage
import uk.motormate.app.data.MotorDatabase
import uk.motormate.app.data.SentReminder
import uk.motormate.app.data.SessionStore
import uk.motormate.app.data.SettingsStore
import uk.motormate.app.domain.Reminders
import uk.motormate.app.widget.HomeWidget
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Runs about once a day, started by Android's WorkManager even if the app is closed or the phone
 * restarted. Android picks the exact moment to save battery, so it may be later than 10:00.
 */
@HiltWorker
class DailyWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val garage: Garage,
    private val db: MotorDatabase,
    private val settings: SettingsStore,
    private val backup: Backup,
    private val sessions: SessionStore,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        garage.tidyFiles(keep = sessions.flow.value?.photos.orEmpty().map { it.fileName }.toSet())
        HomeWidget.refresh(context, garage)
        backup.runAutomatic()?.let { notify(context, "backup", context.getString(R.string.backup_failed), it) }

        // Without permission nothing would show, so leave the reminders unsent until there is.
        if (!canNotify(context)) return Result.success()
        val dao = db.dao()
        val sent = dao.sentReminders().map { it.key }.toSet()
        val days = settings.current().oilCheckEveryDays
        garage.vehicles.first().filter { !it.archived }.forEach { vehicle ->
            Reminders.plan(garage.viewOf(vehicle), sent, days).forEach {
                notify(context, it.key, it.title, it.text)
                dao.save(SentReminder(it.key, LocalDate.now()))
            }
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "reminders"

        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            var next = now.with(LocalTime.of(10, 0))
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<DailyWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next)).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun canNotify(context: Context): Boolean =
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()

        private fun notify(context: Context, key: String, title: String, text: String) {
            if (!canNotify(context)) return
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build()
            context.getSystemService(NotificationManager::class.java).notify(key.hashCode(), notification)
        }
    }
}
