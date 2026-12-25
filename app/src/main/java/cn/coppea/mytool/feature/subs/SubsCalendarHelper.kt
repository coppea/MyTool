package cn.coppea.mytool.feature.subs

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import java.time.ZoneOffset

object SubsCalendarHelper {
    /**
     * Opens the system calendar editor pre-filled with this subscription's next date.
     * Uses ACTION_INSERT so no runtime calendar permission is needed.
     */
    fun addEvent(context: Context, item: SubsItem): Boolean {
        val date = SubsCalculator.parseYmd(item.nextAt) ?: return false
        val beginMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val endMillis = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val title = "${item.name} ${SubsCalculator.amountText(item)}"
        val descParts = buildList {
            add(SubsCalculator.periodLabel(item))
            item.fields.forEach { add("${it.k}: ${it.v}") }
        }

        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, descParts.joinToString("\n"))
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
