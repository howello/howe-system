package com.howe.pregnancy.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 孕周变化推送文案结构测试
 *
 * @author howe
 */
class WeeklyReminderTextTest {

    /** 预产期固定为 2026-12-31，便于推算孕周 */
    private static final LocalDate DUE_DATE = LocalDate.of(2026, 12, 31);

    /** 对应孕 20 周 0 天的日期 */
    private static final LocalDate WEEK_20 = LocalDate.of(2026, 8, 13);

    private static final List<PregnancySeedProvider.WeeklySection> SECTIONS = List.of(
            new PregnancySeedProvider.WeeklySection("胎宝宝本周概况", "宝宝开始长胎脂。各项发育正常。"),
            new PregnancySeedProvider.WeeklySection("准妈妈本周概况", "子宫继续增大。注意下肢水肿。"),
            new PregnancySeedProvider.WeeklySection("心理变化", "注意力转移到胎儿身上。"),
            new PregnancySeedProvider.WeeklySection("关爱提醒", "可以开始感受胎动。期待这种幸福体验。"),
            new PregnancySeedProvider.WeeklySection("饮食建议", "注意补充碘。每周吃 1-2 次海产品。"),
            new PregnancySeedProvider.WeeklySection("准爸爸能做什么", "贴近肚皮感受胎动。")
    );

    @Test
    void 每个小节单独一条并且最后是总结() {
        List<String> messages = WeeklyReminderText.messages(
                DUE_DATE, WEEK_20, 20, SECTIONS, List.of("身长：215-269 mm", "体重：330-382 g"));

        assertThat(messages).hasSize(SECTIONS.size() + 1);
        for (int index = 0; index < SECTIONS.size(); index++) {
            assertThat(messages.get(index))
                    .startsWith("【宝宝 · 孕 20 周 · " + SECTIONS.get(index).title() + "】")
                    .contains(WEEK_20.toString())
                    .endsWith(SECTIONS.get(index).text());
        }
        assertThat(messages.get(messages.size() - 1)).startsWith("【宝宝 · 孕 20 周 · 本周小结】");
    }

    @Test
    void 小节正文按字节配额截断() {
        String longText = "孕期注意事项".repeat(500);
        List<String> messages = WeeklyReminderText.messages(
                DUE_DATE, WEEK_20, 20, List.of(new PregnancySeedProvider.WeeklySection("关爱提醒", longText)), List.of());

        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).length()).isLessThan(longText.length());
        assertThat(messages.get(messages.size() - 1)).startsWith("【宝宝 · 孕 20 周 · 本周小结】");
    }

    @Test
    void 总结包含孕周阶段距预产期发育数据和本周关注() {
        String summary = WeeklyReminderText.summary(DUE_DATE, WEEK_20, 20, SECTIONS,
                List.of("身长：215-269 mm", "体重：330-382 g"));

        assertThat(summary)
                .startsWith("【宝宝 · 孕 20 周 · 本周小结】")
                .contains("20 周 0 天")
                .contains("孕中期")
                .contains("距预产期 140 天")
                .contains("宝宝发育")
                .contains("身长：215-269 mm · 体重：330-382 g")
                .contains("本周关注")
                .contains("【关爱提醒】可以开始感受胎动。")
                .contains("【饮食建议】注意补充碘。")
                .contains("【心理变化】注意力转移到胎儿身上。")
                .endsWith("打开「宝宝」查看完整内容。");
    }

    @Test
    void 缺少小节素材时返回空列表() {
        assertThat(WeeklyReminderText.messages(DUE_DATE, WEEK_20, 20, List.of(), List.of())).isEmpty();
        assertThat(WeeklyReminderText.messages(DUE_DATE, WEEK_20, 20, null, null)).isEmpty();
    }

    @Test
    void 阶段文案按孕周切换() {
        assertThat(WeeklyReminderText.stage(5)).isEqualTo("孕早期");
        assertThat(WeeklyReminderText.stage(20)).isEqualTo("孕中期");
        assertThat(WeeklyReminderText.stage(30)).isEqualTo("孕晚期");
        assertThat(WeeklyReminderText.stage(40)).isEqualTo("足月");
    }

    @Test
    void 首句提取优先句末标点并在过长时截断() {
        assertThat(WeeklyReminderText.firstSentence("第一句。第二句。")).isEqualTo("第一句。");
        assertThat(WeeklyReminderText.firstSentence("  没有标点的长文本  ")).isEqualTo("没有标点的长文本");
        String longText = "字".repeat(100);
        assertThat(WeeklyReminderText.firstSentence(longText)).endsWith("…").hasSize(61);
    }
}
