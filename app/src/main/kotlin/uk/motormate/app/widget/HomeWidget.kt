package uk.motormate.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import uk.motormate.app.MainActivity
import uk.motormate.app.R
import uk.motormate.app.data.Garage
import uk.motormate.app.domain.CarView
import uk.motormate.app.ui.text
import uk.motormate.core.EntryType
import uk.motormate.core.daysText
import javax.inject.Inject

/** What the widget says, worked out apart from the drawing so it can be tested. */
data class WidgetText(val car: String, val miles: String, val next: String, val why: String, val mot: String) {
    companion object {
        fun of(car: CarView): WidgetText {
            val next = car.nextUp.firstOrNull()
            val mot = car.renewals.firstOrNull { it.type == EntryType.MOT }
            return WidgetText(
                car.vehicle.name, car.now?.text() ?: "No mileage yet", next?.title ?: "Nothing due", next?.reason.orEmpty(),
                when {
                    mot == null -> "MOT date not known"
                    mot.daysLeft < 0 -> "MOT has run out"
                    mot.daysLeft == 0L -> "MOT runs out today"
                    else -> "MOT: ${daysText(mot.daysLeft)}"
                },
            )
        }
    }
}

/**
 * The home screen widget. A widget is drawn by the phone's launcher, not by this app, so instead of Compose
 * it's a plain layout file plus a list of things to fill in (RemoteViews).
 */
@AndroidEntryPoint
class HomeWidget : AppWidgetProvider() {
    @Inject lateinit var garage: Garage

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Android may stop the app the moment this returns. goAsync asks for a few seconds more to read the database.
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try { refresh(context, garage) } finally { pending.finish() }
        }
    }

    companion object {
        suspend fun refresh(context: Context, garage: Garage) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, HomeWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, draw(context, garage.current.first()?.let(WidgetText::of)))
        }

        fun draw(context: Context, text: WidgetText?): RemoteViews = RemoteViews(context.packageName, R.layout.widget_home).apply {
            setTextViewText(R.id.widget_car, text?.car ?: "MotorMate")
            setTextViewText(R.id.widget_miles, text?.miles.orEmpty())
            setTextViewText(R.id.widget_next, text?.next ?: "Add a car to start")
            setTextViewText(R.id.widget_why, text?.why.orEmpty())
            setViewVisibility(R.id.widget_why, if (text?.why.isNullOrBlank()) View.GONE else View.VISIBLE)
            setTextViewText(R.id.widget_mot, text?.mot.orEmpty())
            setOnClickPendingIntent(R.id.widget_body, open(context, null))
            listOf(R.id.widget_odometer to EntryType.ODOMETER, R.id.widget_code to EntryType.FAULT, R.id.widget_oil to EntryType.OIL, R.id.widget_fuel to EntryType.FUEL)
                .forEach { (id, type) -> setOnClickPendingIntent(id, open(context, type)) }
        }

        private fun open(context: Context, type: EntryType?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            type?.let { intent.putExtra(MainActivity.QUICK_ADD, it.name) }
            // Each button needs its own number, or Android treats them all as the same one.
            return PendingIntent.getActivity(context, 100 + (type?.ordinal ?: -1), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
