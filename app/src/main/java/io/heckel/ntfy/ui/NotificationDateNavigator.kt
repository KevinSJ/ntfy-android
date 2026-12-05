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
    class Snapshot internal constructor(
        internal val localDatesByPosition: List<LocalDate>,
        internal val utcDayToFirstPosition: Map<Long, Int>,
        internal val sortedUtcDays: LongArray
    ) {
        companion object {
            val EMPTY = Snapshot(emptyList(), emptyMap(), LongArray(0))
        }
    }

    private var snapshot: Snapshot = Snapshot.EMPTY

    val itemCount: Int
        get() = snapshot.localDatesByPosition.size

    val distinctDayCount: Int
        get() = snapshot.sortedUtcDays.size

    val minUtcDayMillis: Long?
        get() = snapshot.sortedUtcDays.firstOrNull()

    val maxUtcDayMillis: Long?
        get() = snapshot.sortedUtcDays.lastOrNull()

    fun update(notifications: List<Notification>) {
        applySnapshot(buildSnapshot(notifications, zoneId))
    }

    fun applySnapshot(snapshot: Snapshot) {
        this.snapshot = snapshot
    }

    fun localDateAt(position: Int): LocalDate? {
        val dates = snapshot.localDatesByPosition
        if (position < 0 || position >= dates.size) return null
        return dates[position]
    }

    fun utcDayMillisAt(position: Int): Long? {
        return localDateAt(position)?.let { localDateToUtcDayMillis(it) }
    }

    /**
     * Returns the adapter position of the first (newest) notification on [utcDayMillis],
     * or if that exact day has no notifications, the first notification on the nearest available day.
     */
    fun targetPositionForUtcDay(utcDayMillis: Long): Int? {
        val current = snapshot
        current.utcDayToFirstPosition[utcDayMillis]?.let { return it }
        val sorted = current.sortedUtcDays
        if (sorted.isEmpty()) return null

        val insertionPoint = Arrays.binarySearch(sorted, utcDayMillis)
        val idx = if (insertionPoint >= 0) insertionPoint else -(insertionPoint + 1)

        val nearestDay = when {
            idx <= 0 -> sorted.first()
            idx >= sorted.size -> sorted.last()
            else -> {
                val older = sorted[idx - 1]
                val newer = sorted[idx]
                if (abs(utcDayMillis - older) <= abs(newer - utcDayMillis)) older else newer
            }
        }
        return current.utcDayToFirstPosition[nearestDay]
    }

    fun createDateValidator(): NotificationDateValidator {
        return NotificationDateValidator(snapshot.sortedUtcDays.copyOf())
    }

    companion object {
        fun buildSnapshot(
            notifications: List<Notification>,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): Snapshot {
            if (notifications.isEmpty()) {
                return Snapshot.EMPTY
            }

            val dates = ArrayList<LocalDate>(notifications.size)
            val firstPosMap = LinkedHashMap<Long, Int>()

            // Cache current local day's [startSec, endSec) bounds to avoid repeated timezone
            // conversions for consecutive notifications falling on the same calendar day.
            var cachedDate: LocalDate? = null
            var cachedDayStartSec = Long.MAX_VALUE
            var cachedDayEndSec = Long.MIN_VALUE

            for (index in notifications.indices) {
                val ts = notifications[index].timestamp
                val localDate = if (cachedDate != null && ts >= cachedDayStartSec && ts < cachedDayEndSec) {
                    cachedDate
                } else {
                    val computed = Instant.ofEpochSecond(ts).atZone(zoneId).toLocalDate()
                    cachedDate = computed
                    cachedDayStartSec = computed.atStartOfDay(zoneId).toEpochSecond()
                    cachedDayEndSec = computed.plusDays(1).atStartOfDay(zoneId).toEpochSecond()
                    val utcDayMillis = localDateToUtcDayMillis(computed)
                    if (!firstPosMap.containsKey(utcDayMillis)) {
                        firstPosMap[utcDayMillis] = index
                    }
                    computed
                }
                dates.add(localDate)
            }

            val sorted = firstPosMap.keys.toLongArray()
            Arrays.sort(sorted)

            return Snapshot(dates, firstPosMap, sorted)
        }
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
