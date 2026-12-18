package com.howe.pregnancy.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 待办推送文案单元测试
 *
 * <p>重点覆盖提醒组：同一次设置的早晚时刻应合并成「一天两次」，
 * 下次提醒指向组内接下来最早的一条，而不是固定跳到隔天。</p>
 *
 * @author howe
 */
class TodoReminderTextTest {

    /** 业务今天 */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    /** 早晚两个时刻 */
    private static final List<LocalTime> MORNING_EVENING =
            List.of(LocalTime.of(8, 0), LocalTime.of(20, 0));

    /**
     * 早间通知：一天两次，下次提醒是今天 20:00
     */
    @Test
    void morningReminderPointsToTonight() {
        String text = TodoReminderText.build("吃药", TODAY, LocalTime.of(8, 0), true, 1, TODAY, null,
                MORNING_EVENING, TODAY, LocalTime.of(20, 0), TODAY);
        assertTrue(text.contains("节奏：一天两次"), text);
        assertTrue(text.contains("下次提醒是今天 20:00"), text);
    }

    /**
     * 晚间通知：一天两次，下次提醒是明天 08:00
     */
    @Test
    void eveningReminderPointsToTomorrowMorning() {
        String text = TodoReminderText.build("吃药", TODAY, LocalTime.of(20, 0), true, 1, TODAY.plusDays(1), null,
                MORNING_EVENING, TODAY.plusDays(1), LocalTime.of(8, 0), TODAY);
        assertTrue(text.contains("节奏：一天两次"), text);
        assertTrue(text.contains("下次提醒是明天 08:00"), text);
    }

    /**
     * 删除晚间系列后只剩一个时刻，频率回到一天一次
     */
    @Test
    void singleTimeFallsBackToOnePerDay() {
        String text = TodoReminderText.build("吃药", TODAY, LocalTime.of(8, 0), true, 1, null, null,
                List.of(LocalTime.of(8, 0)), TODAY.plusDays(1), LocalTime.of(8, 0), TODAY);
        assertTrue(text.contains("节奏：一天一次"), text);
        assertTrue(text.contains("下次提醒是明天 08:00"), text);
    }

    /**
     * 间隔多天且一天多次时同时说明天数与次数
     */
    @Test
    void intervalAndTimesCombine() {
        String text = TodoReminderText.build("产检准备", TODAY, LocalTime.of(8, 0), true, 3, null, null,
                MORNING_EVENING, TODAY, LocalTime.of(20, 0), TODAY);
        assertTrue(text.contains("节奏：每 3 天两次"), text);
    }

    /**
     * 没有组内后续记录时按间隔推算下一次
     */
    @Test
    void fallbackUsesInterval() {
        String text = TodoReminderText.build("吃药", TODAY, LocalTime.of(8, 0), true, 1, null, null,
                List.of(LocalTime.of(8, 0)), null, null, TODAY);
        assertTrue(text.contains("下次提醒是明天 08:00"), text);
    }

    /** 间隔跨过结束日时不预告不存在的下一次提醒。 */
    @Test
    void lastOccurrenceDoesNotPredictAnotherReminder() {
        String text = TodoReminderText.build("喝一口水", TODAY, LocalTime.of(20, 0), true, 3, TODAY.plusDays(1), null,
                MORNING_EVENING, null, null, TODAY);
        assertTrue(text.contains("最后一次提醒"), text);
        assertFalse(text.contains("下次提醒"), text);
    }

    /** 一次性任务只有一次时不提示下一次。 */
    @Test
    void oneTimeReminderSaysOnce() {
        String text = TodoReminderText.build("拿报告", TODAY, LocalTime.of(9, 30), false, 1, null, null,
                List.of(LocalTime.of(9, 30)), null, null, TODAY);
        assertTrue(text.contains("这件事只提醒这一次"), text);
        assertFalse(text.contains("下次提醒"), text);
    }

    /**
     * 一次性任务同一次设置两个时刻时，早上的通知提示接下来的晚间时刻
     */
    @Test
    void oneTimeReminderMentionsSecondTime() {
        String text = TodoReminderText.build("拿报告", TODAY, LocalTime.of(9, 30), false, 1, null, null,
                List.of(LocalTime.of(9, 30), LocalTime.of(15, 0)), TODAY, LocalTime.of(15, 0), TODAY);
        assertTrue(text.contains("接下来还有一次提醒：今天 15:00"), text);
    }

    /**
     * 备注为空时不输出空提示行
     */
    @Test
    void blankNoteIsSkipped() {
        String text = TodoReminderText.build("吃药", TODAY, LocalTime.of(8, 0), true, 1, null, "  ",
                MORNING_EVENING, TODAY, LocalTime.of(20, 0), TODAY);
        assertFalse(text.contains("小提示"), text);
    }

    /**
     * 问候语按时间段变化
     */
    @Test
    void greetingFollowsTime() {
        assertEquals("早安，今天的第一件小事", TodoReminderText.greetingOf(LocalTime.of(8, 0)));
        assertEquals("晚上好，慢慢来", TodoReminderText.greetingOf(LocalTime.of(20, 0)));
        assertEquals("待办提醒", TodoReminderText.greetingOf(null));
    }
}
