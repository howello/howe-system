package com.howe.pregnancy.util;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 待办推送文案
 *
 * <p>语气放轻：先问候、再讲清楚「什么时候做什么」，最后温和收尾。
 * 周期任务的频率按同一次设置的提醒组统计（早晚两条算「一天两次」），
 * 下一次提醒取组内接下来最早的一条，而不是固定跳到隔天同一时刻。</p>
 *
 * <p>纯函数实现，不依赖 Spring 上下文，便于单独测试文案结构。</p>
 *
 * @author howe
 */
public final class TodoReminderText {

    /** 中文小数字，索引即数量（0 未使用） */
    private static final String[] CHINESE_COUNTS =
            {"零", "一", "两", "三", "四", "五", "六", "七", "八", "九", "十"};

    /**
     * 工具类不允许实例化
     */
    private TodoReminderText() {
    }

    /**
     * 组装待办推送文案
     *
     * @param title      待办名称
     * @param dueDate    本次待办日期
     * @param dueTime    本次待办时刻
     * @param repeat     是否周期任务
     * @param interval   提醒间隔天数
     * @param note       备注，可为空
     * @param groupTimes 提醒组内仍有效的时刻，可为空
     * @param nextDate   下一次提醒日期，可为空；为空时按间隔推算
     * @param nextTime   下一次提醒时刻，可为空；为空时沿用本次时刻
     * @param today      业务今天，用于「今天 / 明天 / 后天」的表述
     * @return 推送文本
     */
    public static String build(String title, LocalDate dueDate, LocalTime dueTime, boolean repeat, int interval,
                               String note, List<LocalTime> groupTimes, LocalDate nextDate, LocalTime nextTime,
                               LocalDate today) {
        String time = formatTime(dueTime);
        StringBuilder content = new StringBuilder("【宝宝 · ")
                .append(greetingOf(dueTime)).append("】\n\n")
                .append("该「").append(title).append("」啦～\n")
                .append("今天的安排：").append(PregnancyTimeUtils.formatDate(dueDate)).append(" ").append(time);
        if (repeat) {
            content.append("\n节奏：").append(rhythmText(interval, groupTimes == null ? 0 : groupTimes.size()))
                    .append("，下次提醒是")
                    .append(nextText(dueDate, dueTime, interval, nextDate, nextTime, today));
        } else if (nextDate != null && nextTime != null) {
            // 同一次设置多个时刻时，一次性任务也可能还有下一次。
            content.append("\n接下来还有一次提醒：").append(dayText(nextDate, today))
                    .append(" ").append(formatTime(nextTime));
        } else {
            content.append("\n这件事只提醒这一次");
        }
        if (note != null && !note.isBlank()) {
            content.append("\n小提示：").append(note.trim());
        }
        return content.append("\n\n").append(repeat
                        ? "慢慢来，按自己的节奏就好。愿你今天也被好好照顾 🌿"
                        : "忙完记得回来勾掉它，今天也辛苦啦 🌿")
                .append("\n打开「宝宝」就能看到这条待办。").toString();
    }

    /**
     * 按提醒时刻选择温和的问候语
     *
     * @param time 待办时刻
     * @return 问候语
     */
    public static String greetingOf(LocalTime time) {
        if (time == null) {
            return "待办提醒";
        }
        int hour = time.getHour();
        if (hour < 6) return "夜深了，轻轻提醒一下";
        if (hour < 11) return "早安，今天的第一件小事";
        if (hour < 14) return "午间小提醒";
        if (hour < 18) return "下午好，别忘了这件事";
        if (hour < 22) return "晚上好，慢慢来";
        return "睡前再看一眼";
    }

    /**
     * 周期任务的频率文案
     *
     * @param interval  间隔天数
     * @param timeCount 提醒组内有效时刻数，小于 1 按 1 处理
     * @return 例如「一天两次」「每 2 天一次」
     */
    private static String rhythmText(int interval, int timeCount) {
        int times = Math.max(1, timeCount);
        String count = chineseCount(times);
        if (interval <= 1) {
            return times == 1 ? "一天一次" : "一天" + count + "次";
        }
        return times == 1 ? "每 " + interval + " 天一次" : "每 " + interval + " 天" + count + "次";
    }

    /**
     * 下一次提醒的展示文案
     *
     * @param dueDate  本次日期
     * @param dueTime  本次时刻
     * @param interval 间隔天数
     * @param nextDate 组内下一条的日期，可为空
     * @param nextTime 组内下一条的时刻，可为空
     * @param today    业务今天
     * @return 例如「今天 20:00」「明天 08:00」
     */
    private static String nextText(LocalDate dueDate, LocalTime dueTime, int interval,
                                   LocalDate nextDate, LocalTime nextTime, LocalDate today) {
        if (nextDate != null && nextTime != null) {
            return dayText(nextDate, today) + " " + formatTime(nextTime);
        }
        // 组内没有后续记录时退回按间隔推算。
        LocalDate fallback = dueDate.plusDays(Math.max(1, interval));
        return dayText(fallback, today) + " " + formatTime(dueTime);
    }

    /**
     * 相对日期表述
     *
     * @param date  目标日期
     * @param today 业务今天
     * @return 今天 / 明天 / 后天 / M月d日 / 完整日期
     */
    private static String dayText(LocalDate date, LocalDate today) {
        if (date.equals(today)) {
            return "今天";
        }
        if (date.equals(today.plusDays(1))) {
            return "明天";
        }
        if (date.equals(today.plusDays(2))) {
            return "后天";
        }
        if (date.getYear() == today.getYear()) {
            return date.getMonthValue() + "月" + date.getDayOfMonth() + "日";
        }
        return PregnancyTimeUtils.formatDate(date);
    }

    /** 数量转中文，超出十位时用数字。 */
    private static String chineseCount(int count) {
        return count >= 0 && count < CHINESE_COUNTS.length ? CHINESE_COUNTS[count] : String.valueOf(count);
    }

    /** 时刻统一显示为 HH:mm。 */
    private static String formatTime(LocalTime time) {
        return time == null ? "--:--" : String.format("%02d:%02d", time.getHour(), time.getMinute());
    }
}
