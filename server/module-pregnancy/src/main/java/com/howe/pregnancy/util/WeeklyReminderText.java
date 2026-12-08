package com.howe.pregnancy.util;

import com.howe.common.notify.wecom.WeComTextUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 孕周变化推送文案
 *
 * <p>每周按素材小节各发一条，最后补一条本周小结。单条内容仍按企业微信 text
 * 消息的字节上限截断，避免整条消息被截掉后半段。</p>
 *
 * <p>纯函数实现，不依赖 Spring 上下文，便于单独测试文案结构。</p>
 *
 * @author howe
 */
public final class WeeklyReminderText {

    /** 单个板块正文的字节配额 */
    private static final int SECTION_MAX_BYTES = 900;

    /** 小结里本周关注部分的字节配额 */
    private static final int CONCERN_MAX_BYTES = 700;

    /** 小结里发育数据的字节配额 */
    private static final int MEASUREMENT_MAX_BYTES = 300;

    /** 小结优先提取首句的板块，顺序即展示顺序 */
    private static final List<String> SUMMARY_TOPICS = List.of("关爱提醒", "饮食建议", "心理变化", "常见问题");

    /**
     * 工具类不允许实例化
     */
    private WeeklyReminderText() {
    }

    /**
     * 组装孕周变化的全部推送消息
     *
     * @param dueDate      预产期
     * @param date         推送日期
     * @param week         孕周
     * @param sections     当周小节
     * @param measurements 当周发育数据
     * @return 按发送顺序排列的消息，缺少小节素材时返回空列表
     */
    public static List<String> messages(LocalDate dueDate, LocalDate date, int week,
                                        List<PregnancySeedProvider.WeeklySection> sections,
                                        List<String> measurements) {
        if (sections == null || sections.isEmpty()) {
            return List.of();
        }
        List<String> messages = new ArrayList<>(sections.size() + 1);
        for (PregnancySeedProvider.WeeklySection section : sections) {
            messages.add("【宝宝 · 孕 " + week + " 周 · " + section.title() + "】\n" + date
                    + "\n\n" + WeComTextUtils.truncateUtf8(section.text(), SECTION_MAX_BYTES));
        }
        messages.add(summary(dueDate, date, week, sections, measurements));
        return messages;
    }

    /**
     * 组装收尾小结：孕周阶段、距预产期天数、发育数据与本周关注点
     *
     * @param dueDate      预产期
     * @param date         推送日期
     * @param week         孕周
     * @param sections     当周小节
     * @param measurements 当周发育数据
     * @return 小结消息
     */
    public static String summary(LocalDate dueDate, LocalDate date, int week,
                                 List<PregnancySeedProvider.WeeklySection> sections,
                                 List<String> measurements) {
        StringBuilder result = new StringBuilder("【宝宝 · 孕 ").append(week).append(" 周 · 本周小结】\n")
                .append(GestationUtils.formatGestation(dueDate, date)).append(" · ").append(stage(week));
        Long daysUntilDue = GestationUtils.daysUntilDue(date, dueDate);
        if (daysUntilDue != null) {
            result.append(" · ").append(daysUntilDue >= 0
                    ? "距预产期 " + daysUntilDue + " 天" : "已超预产期 " + (-daysUntilDue) + " 天");
        }
        if (measurements != null && !measurements.isEmpty()) {
            result.append("\n\n宝宝发育\n")
                    .append(WeComTextUtils.truncateUtf8(String.join(" · ", measurements), MEASUREMENT_MAX_BYTES));
        }
        List<String> concerns = new ArrayList<>();
        if (sections != null) {
            for (String topic : SUMMARY_TOPICS) {
                sections.stream().filter(section -> topic.equals(section.title())).findFirst()
                        .map(section -> firstSentence(section.text()))
                        .filter(text -> !text.isEmpty())
                        .ifPresent(text -> concerns.add("【" + topic + "】" + text));
            }
        }
        if (!concerns.isEmpty()) {
            result.append("\n\n本周关注\n")
                    .append(WeComTextUtils.truncateUtf8(String.join("\n\n", concerns), CONCERN_MAX_BYTES));
        }
        return result.append("\n\n打开「宝宝」查看完整内容。").toString();
    }

    /**
     * 孕周对应的阶段文案
     *
     * @param week 孕周
     * @return 孕早期 / 孕中期 / 孕晚期 / 足月
     */
    static String stage(int week) {
        if (week < 14) {
            return "孕早期";
        }
        if (week < 28) {
            return "孕中期";
        }
        return week < 37 ? "孕晚期" : "足月";
    }

    /**
     * 取正文首句，没有句末标点时截取前 60 字
     *
     * @param text 正文
     * @return 一行提示
     */
    static String firstSentence(String text) {
        String compact = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (compact.isEmpty()) {
            return "";
        }
        int end = -1;
        for (String mark : new String[]{"。", "！", "？", "!", "?"}) {
            int index = compact.indexOf(mark);
            if (index >= 0 && (end < 0 || index < end)) {
                end = index + mark.length();
            }
        }
        if (end > 0 && end <= 80) {
            return compact.substring(0, end);
        }
        return compact.length() > 60 ? compact.substring(0, 60) + "…" : compact;
    }
}
