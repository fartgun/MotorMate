package uk.motormate.app

import android.app.Application
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import uk.motormate.core.EntryType
import uk.motormate.app.work.DailyWorker
import javax.inject.Inject

@HiltAndroidApp
class MotorMateApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        DailyWorker.createChannel(this)
        DailyWorker.schedule(this)
        addShortcuts()
    }

    /** The menu shown by holding down the app's icon, for logging without going through the home screen. */
    private fun addShortcuts() {
        val shortcuts = listOf(
            Triple(EntryType.ODOMETER, "Odometer", R.drawable.shortcut_odometer),
            Triple(EntryType.FAULT, "Fault code", R.drawable.shortcut_code),
            Triple(EntryType.OIL, "Oil", R.drawable.shortcut_oil),
            Triple(EntryType.FUEL, "Fuel", R.drawable.shortcut_fuel),
        ).map { (type, label, icon) ->
            ShortcutInfoCompat.Builder(this, type.name).setShortLabel(label)
                .setIcon(IconCompat.createWithResource(this, icon))
                .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(MainActivity.QUICK_ADD, type.name))
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(this, shortcuts)
    }
}
