// 日历页 ViewModel 单测：导航态持久化（SavedStateHandle）、选中/重置/归位、快照与密度加载。
package com.goodhub.goodtools

import androidx.lifecycle.SavedStateHandle
import com.goodhub.goodtools.core.calendar.CalendarFeed
import com.goodhub.goodtools.core.calendar.CalendarFeedProvider
import com.goodhub.goodtools.core.calendar.CalendarQueryResult
import com.goodhub.goodtools.core.calendar.CompositeCalendarProvider
import com.goodhub.goodtools.core.calendar.SystemCalendarPort
import com.goodhub.goodtools.core.calendar.SystemCalendarRawEvent
import com.goodhub.goodtools.core.ports.CalendarPort
import com.goodhub.goodtools.core.ports.CalendarSnapshotPort
import com.goodhub.goodtools.core.service.InMemoryMarkerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    // 复用快照端口的测试替身（与生产同构：CompositeCalendarProvider + 内存标记库）。
    private class EmptyIcs : CalendarFeedProvider {
        override fun query(
            rangeStart: String,
            rangeEnd: String,
            timezone: String?,
            feedIds: List<String>?,
            includeSystem: Boolean,
        ): CalendarQueryResult = CalendarQueryResult(emptyList())

        override fun feeds(): List<CalendarFeed> = emptyList()
        override fun refresh(feedId: String?): Int = 0
    }

    private class FakeSystem : SystemCalendarPort {
        override fun readEvents(rangeStart: String, rangeEnd: String): List<SystemCalendarRawEvent> =
            emptyList()
    }

    private fun vm(): CalendarViewModel {
        val snapshotPort = CalendarSnapshotPort(
            feeds = CompositeCalendarProvider(EmptyIcs(), system = FakeSystem(), maskPiiEnabled = { true }),
            markers = InMemoryMarkerStore(),
        )
        return CalendarViewModel(CalendarPort(), snapshotPort, SavedStateHandle(), dispatcher)
    }

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tear() {
        Dispatchers.resetMain()
    }

    @Test
    fun `导航态 setter 即时更新 StateFlow`() {
        val v = vm()
        v.setYear(2030)
        v.setMonth(6)
        v.setMode(CalZoomMode.year)
        v.setPanelFull(true)
        v.setShowDatePicker(true)
        assertEquals(2030, v.year.value)
        assertEquals(6, v.month.value)
        assertEquals(CalZoomMode.year, v.mode.value)
        assertTrue(v.panelFull.value)
        assertTrue(v.showDatePicker.value)
    }

    @Test
    fun `selectDate 设置选中日并展开面板并触发快照加载`() {
        val v = vm()
        v.selectDate("2026-10-01")
        assertEquals("2026-10-01", v.selectedDate.value)
        assertTrue(v.panelExpanded.value)
        // 快照异步加载（Unconfined 同步完成），非错误态。
        assertNotNull(v.snapshot.value)
        assertNull(v.snapshot.value?.errorCode)
    }

    @Test
    fun `resetSelection 清空选中与面板与快照`() {
        val v = vm()
        v.selectDate("2026-10-01")
        v.resetSelection()
        assertNull(v.selectedDate.value)
        assertFalse(v.panelExpanded.value)
        assertNull(v.snapshot.value)
        assertFalse(v.snapshotLoading.value)
    }

    @Test
    fun `goToday 归位到今天、切回月档并选中今天`() {
        val v = vm()
        v.setYear(2000)
        v.setMonth(1)
        v.setMode(CalZoomMode.year)
        v.goToday(LocalDate.now())
        assertEquals(LocalDate.now().year, v.year.value)
        assertEquals(LocalDate.now().monthValue, v.month.value)
        assertEquals(CalZoomMode.month, v.mode.value)
        assertEquals(LocalDate.now().toString(), v.selectedDate.value)
    }

    @Test
    fun `loadDensities 按当前档补齐缺失缓存（空结果也占位）`() {
        val v = vm()
        v.loadDensities(2026, 10, CalZoomMode.month)
        // 月键缓存应填充，避免重复拉取。
        assertTrue(v.densityCache.value.containsKey("2026-10"))
        // 月档不拉年键。
        assertFalse(v.densityCache.value.containsKey("Y:2026"))
    }

    @Test
    fun `loadDensities 年档同时补齐月键与年键`() {
        val v = vm()
        v.loadDensities(2026, 10, CalZoomMode.year)
        assertTrue(v.densityCache.value.containsKey("2026-10"))
        assertTrue(v.densityCache.value.containsKey("Y:2026"))
    }
}
