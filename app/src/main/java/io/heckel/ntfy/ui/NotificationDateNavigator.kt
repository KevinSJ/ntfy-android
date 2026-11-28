package io.heckel.ntfy.ui

import android.os.Parcel
import android.os.Parcelable
import com.google.android.material.datepicker.CalendarConstraints
import io.heckel.ntfy.db.Notification
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Arrays
import java.util.Locale
import kotlin.math.abs

/**
 * Indexes a chronologically ordered (newest-first) list of notifications by local calendar date
 * to support instant jump-to-date lookups, MaterialDatePicker constraints, and readable date labels.
 */
class NotificationDateNavigator(
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    private var localDatesByPosition: List<LocalDate> = emptyList()
    private var utcDayToFirstPosition: LinkedHashMap<Long, Int> = linkedMapOf()
    private var sortedUtcDays: LongArray = LongArray(0)

    val itemCount: Int
        get() = localDatesByPosition.size

    val distinctDayCount: Int
        get() = sortedUtcDays.size

    val minUtcDayMillis: Long?
        get() = sortedUtcDays.firstOrNull()

    val maxUtcDayMillis: Long?
        get() = sortedUtcDays.lastOrNull()

    fun update(notifications: List<Notification>) {
        if (notifications.isEmpty()) {
            localDatesByPosition = emptyList()
            utcDayToFirstPosition = linkedMapOf()
            sortedUtcDays = LongArray(0)
            return
        }

        val dates = ArrayList<LocalDate>(notifications.size)
        val firstPosMap = LinkedHashMap<Long, Int>()
        for (index in notifications.indices) {
            val localDate = Instant.ofEpochSecond(notifications[index].timestamp)
                .atZone(zoneId)
                .toLocalDate()
            dates.add(localDate)
            val utcDayMillis = localDateToUtcDayMillis(localDate)
            if (!firstPosMap.containsKey(utcDayMillis)) {
                firstPosMap[utcDayMillis] = index
            }
        }

        val sorted = firstPosMap.keys.toLongArray()
        Arrays.sort(sorted)

        localDatesByPosition = dates
        utcDayToFirstPosition = firstPosMap
        sortedUtcDays = sorted
    }

    fun localDateAt(position: Int): LocalDate? {
        if (position < 0 || position >= localDatesByPosition.size) return null
        return localDatesByPosition[position]
    }

    fun utcDayMillisAt(position: Int): Long? {
        return localDateAt(position)?.let { localDateToUtcDayMillis(it) }
    }

    /**
     * Returns the adapter position of the first (newest) notification on [utcDayMillis],
     * or if that exact day has no notifications, the first notification on the nearest available day.
     */
    fun targetPositionForUtcDay(utcDayMillis: Long): Int? {
        utcDayToFirstPosition[utcDayMillis]?.let { return it }
        if (sortedUtcDays.isEmpty()) return null

        val insertionPoint = Arrays.binarySearch(sortedUtcDays, utcDayMillis)
        val idx = if (insertionPoint >= 0) insertionPoint else -(insertionPoint + 1)

        val nearestDay = when {
            idx <= 0 -> sortedUtcDays.first()
            idx >= sortedUtcDays.size -> sortedUtcDays.last()
            else -> {
                val older = sortedUtcDays[idx - 1]
                val newer = sortedUtcDays[idx]
                if (abs(utcDayMillis - older) <= abs(newer - utcDayMillis)) older else newer
            }
        }
        return utcDayToFirstPosition[nearestDay]
    }

    fun createDateValidator(): NotificationDateValidator {
        return NotificationDateValidator(sortedUtcDays.copyOf())
    }

    companion object {
        fun localDateToUtcDayMillis(date: LocalDate): Long {
            return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }

        fun formatDateLabel(
            date: LocalDate,
            today: LocalDate,
            todayLabel: String,
            yesterdayLabel: String,
            locale: Locale = Locale.getDefault()
        ): String {
            return when (date) {
                today -> todayLabel
                today.minusDays(1) -> yesterdayLabel
                else -> {
                    val pattern = if (date.year == today.year) "MMM d" else "MMM d, yyyy"
                    date.format(DateTimeFormatter.ofPattern(pattern, locale))
                }
            }
        }
    }
}

/**
 * [CalendarConstraints.DateValidator] that enables only calendar days that contain
 * at least one notification in the current subscription.
 */
class NotificationDateValidator(
    private val sortedValidUtcDays: LongArray
) : CalendarConstraints.DateValidator {

    override fun isValid(date: Long): Boolean {
        return Arrays.binarySearch(sortedValidUtcDays, date) >= 0
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeLongArray(sortedValidUtcDays)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NotificationDateValidator) return false
        return sortedValidUtcDays.contentEquals(other.sortedValidUtcDays)
    }

    override fun hashCode(): Int {
        return sortedValidUtcDays.contentHashCode()
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<NotificationDateValidator> =
            object : Parcelable.Creator<NotificationDateValidator> {
                override fun createFromParcel(source: Parcel): NotificationDateValidator {
                    val days = source.createLongArray() ?: LongArray(0)
                    return NotificationDateValidator(days)
                }

                override fun newArray(size: Int): Array<NotificationDateValidator?> {
                    return arrayOfNulls(size)
                }
            }
    }
}
