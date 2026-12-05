package io.heckel.ntfy.ui

import io.heckel.ntfy.db.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class NotificationDateNavigatorTest {

    private val utc = ZoneId.of("UTC")
    private val pacific = ZoneId.of("America/Los_Angeles")

    private fun notificationAt(id: String, dateTime: LocalDateTime, zone: ZoneId = utc): Notification {
        val epochSec = dateTime.atZone(zone).toEpochSecond()
        return Notification(
            id = id,
            subscriptionId = 1L,
            timestamp = epochSec,
            sequenceId = id,
            title = "Title $id",
            message = "Message $id",
            contentType = "",
            encoding = "",
            notificationId = 0,
            priority = 3,
            tags = "",
            click = "",
            icon = null,
            actions = null,
            attachment = null,
            deleted = false
        )
    }

    @Test
    fun emptyList_returnsEmptyBoundsAndNullLookups() {
        val navigator = NotificationDateNavigator(utc)
        navigator.update(emptyList())

        assertEquals(0, navigator.itemCount)
        assertEquals(0, navigator.distinctDayCount)
        assertNull(navigator.minUtcDayMillis)
        assertNull(navigator.maxUtcDayMillis)
        assertNull(navigator.localDateAt(0))
        assertNull(navigator.targetPositionForUtcDay(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 28))))
        assertFalse(navigator.createDateValidator().isValid(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 28))))
    }

    @Test
    fun update_indexesFirstPositionPerLocalDay_newestFirst() {
        val navigator = NotificationDateNavigator(utc)
        val notifications = listOf(
            notificationAt("n1", LocalDateTime.of(2026, 11, 28, 18, 0)), // pos 0 - Nov 28
            notificationAt("n2", LocalDateTime.of(2026, 11, 28, 9, 15)), // pos 1 - Nov 28
            notificationAt("n3", LocalDateTime.of(2026, 11, 25, 22, 0)), // pos 2 - Nov 25
            notificationAt("n4", LocalDateTime.of(2026, 11, 25, 11, 0)), // pos 3 - Nov 25
            notificationAt("n5", LocalDateTime.of(2026, 11, 10, 8, 30)), // pos 4 - Nov 10
        )
        navigator.update(notifications)

        val nov28 = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 28))
        val nov25 = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 25))
        val nov10 = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 10))
        val nov20 = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 20))

        assertEquals(5, navigator.itemCount)
        assertEquals(3, navigator.distinctDayCount)
        assertEquals(nov10, navigator.minUtcDayMillis)
        assertEquals(nov28, navigator.maxUtcDayMillis)

        // Exact day lookups jump to the first (newest) notification on that day
        assertEquals(0, navigator.targetPositionForUtcDay(nov28))
        assertEquals(2, navigator.targetPositionForUtcDay(nov25))
        assertEquals(4, navigator.targetPositionForUtcDay(nov10))

        // Validator enables only dates with notifications
        val validator = navigator.createDateValidator()
        assertTrue(validator.isValid(nov28))
        assertTrue(validator.isValid(nov25))
        assertTrue(validator.isValid(nov10))
        assertFalse(validator.isValid(nov20))
    }

    @Test
    fun targetPositionForUtcDay_fallsBackToNearestAvailableDay() {
        val navigator = NotificationDateNavigator(utc)
        val notifications = listOf(
            notificationAt("n1", LocalDateTime.of(2026, 11, 28, 12, 0)), // pos 0
            notificationAt("n2", LocalDateTime.of(2026, 11, 20, 12, 0)), // pos 1
            notificationAt("n3", LocalDateTime.of(2026, 11, 10, 12, 0)), // pos 2
        )
        navigator.update(notifications)

        // Nov 26 is closer to Nov 28 than Nov 20
        assertEquals(0, navigator.targetPositionForUtcDay(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 26))))
        // Nov 22 is closer to Nov 20 than Nov 28
        assertEquals(1, navigator.targetPositionForUtcDay(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 22))))
        // Before oldest -> clamps to oldest (pos 2)
        assertEquals(2, navigator.targetPositionForUtcDay(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 1, 1))))
        // After newest -> clamps to newest (pos 0)
        assertEquals(0, navigator.targetPositionForUtcDay(NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 12, 31))))
    }

    @Test
    fun update_respectsLocalTimeZoneBoundaries() {
        val navigator = NotificationDateNavigator(pacific)
        // 2026-11-27 23:30 PST is 2026-11-28 07:30 UTC, but in Pacific time it's still Nov 27
        val lateNightLocal = notificationAt("n1", LocalDateTime.of(2026, 11, 27, 23, 30), pacific)
        navigator.update(listOf(lateNightLocal))

        assertEquals(LocalDate.of(2026, 11, 27), navigator.localDateAt(0))
        val nov27Utc = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 27))
        val nov28Utc = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 28))
        assertTrue(navigator.createDateValidator().isValid(nov27Utc))
        assertFalse(navigator.createDateValidator().isValid(nov28Utc))
    }

    @Test
    fun formatDateLabel_formatsTodayYesterdaySameYearAndOtherYear() {
        val today = LocalDate.of(2026, 11, 28)

        assertEquals(
            "Today",
            NotificationDateNavigator.formatDateLabel(today, today, "Today", "Yesterday", Locale.US)
        )
        assertEquals(
            "Yesterday",
            NotificationDateNavigator.formatDateLabel(LocalDate.of(2026, 11, 27), today, "Today", "Yesterday", Locale.US)
        )
        assertEquals(
            "Nov 14",
            NotificationDateNavigator.formatDateLabel(LocalDate.of(2026, 11, 14), today, "Today", "Yesterday", Locale.US)
        )
        assertEquals(
            "Oct 3, 2025",
            NotificationDateNavigator.formatDateLabel(LocalDate.of(2025, 10, 3), today, "Today", "Yesterday", Locale.US)
        )
    }

    @Test
    fun buildSnapshot_handlesManySameDayItemsAndDstTransition() {
        // 2026-11-01 is fall-back DST day (25 hours) in America/Los_Angeles
        val notifications = mutableListOf<Notification>()
        // 500 items on Nov 2
        for (i in 0 until 500) {
            notifications.add(notificationAt("nov2-$i", LocalDateTime.of(2026, 11, 2, 23, 0).minusMinutes(i.toLong()), pacific))
        }
        // 2 items on Nov 1 (fall-back DST day: late night and early morning)
        notifications.add(notificationAt("nov1-late", LocalDateTime.of(2026, 11, 1, 23, 30), pacific))
        notifications.add(notificationAt("nov1-early", LocalDateTime.of(2026, 11, 1, 0, 15), pacific))
        // 1 item on Oct 31
        notifications.add(notificationAt("oct31", LocalDateTime.of(2026, 10, 31, 23, 45), pacific))

        val snapshot = NotificationDateNavigator.buildSnapshot(notifications, pacific)
        val navigator = NotificationDateNavigator(pacific)
        navigator.applySnapshot(snapshot)

        assertEquals(503, navigator.itemCount)
        assertEquals(3, navigator.distinctDayCount)
        assertEquals(LocalDate.of(2026, 11, 2), navigator.localDateAt(0))
        assertEquals(LocalDate.of(2026, 11, 2), navigator.localDateAt(499))
        assertEquals(LocalDate.of(2026, 11, 1), navigator.localDateAt(500))
        assertEquals(LocalDate.of(2026, 11, 1), navigator.localDateAt(501))
        assertEquals(LocalDate.of(2026, 10, 31), navigator.localDateAt(502))

        val nov2Utc = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 2))
        val nov1Utc = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 11, 1))
        val oct31Utc = NotificationDateNavigator.localDateToUtcDayMillis(LocalDate.of(2026, 10, 31))
        assertEquals(0, navigator.targetPositionForUtcDay(nov2Utc))
        assertEquals(500, navigator.targetPositionForUtcDay(nov1Utc))
        assertEquals(502, navigator.targetPositionForUtcDay(oct31Utc))
    }
}
