package com.howe.pregnancy.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.howe.pregnancy.domain.vo.GrowthVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 加载随孕期模块发布的种子和只读资料
 *
 * <p>产检时间表与待产包清单来自审定素材，整理为随模块发布的只读 JSON；
 * 首次读取时幂等初始化，已存在稳定键的行跳过，不覆盖用户修改，也不恢复已软删的行。</p>
 *
 * @author howe
 */
@Slf4j
@Component
public class PregnancySeedProvider {

    /** 种子资源路径 */
    private static final String SEED_RESOURCE = "pregnancy/seed-content.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 已读取的资源，失败的读取允许重试。 */
    private final ConcurrentMap<String, JsonNode> resources = new ConcurrentHashMap<>();

    /**
     * 取种子根节点
     *
     * @return JSON 根节点，读取失败返回 null
     */
    public JsonNode root() {
        return resources.computeIfAbsent(SEED_RESOURCE, this::read);
    }

    /** 读取每日和每周变化素材。 */
    public JsonNode growth() {
        return resources.computeIfAbsent("pregnancy/growth-content.json", this::read);
    }

    /** 按孕日读取内容，单侧缺少当日素材时使用同孕周概况。 */
    public GrowthVO.SideContent dailyGrowth(String side, Integer day, Integer week) {
        JsonNode root = growth();
        if (root == null) return null;
        if (GestationUtils.hasDailyContent(day)) {
            JsonNode text = root.path(side + "Daily").path(String.valueOf(day));
            if (text.isTextual() && !text.asText().isBlank()) {
                GrowthVO.SideContent content = new GrowthVO.SideContent();
                content.setSource("DAILY");
                content.setText(text.asText());
                content.setWeekly(false);
                return content;
            }
        }
        String text = weeklyGrowth(side, week);
        if (text == null) return null;
        GrowthVO.SideContent content = new GrowthVO.SideContent();
        content.setSource("WEEKLY");
        content.setText(text);
        content.setWeekly(true);
        return content;
    }

    /**
     * 孕周内容小节
     *
     * @param title 小节标题
     * @param text  小节正文，段落之间以空行分隔
     */
    public record WeeklySection(String title, String text) {
    }

    /**
     * 取指定孕周的全部小节，保持素材中的原始顺序。
     *
     * @param week 孕周
     * @return 非空小节列表，缺少素材时返回空列表
     */
    public List<WeeklySection> weeklySections(Integer week) {
        JsonNode root = growth();
        if (root == null || !GestationUtils.hasWeeklyContent(week)) {
            return List.of();
        }
        List<WeeklySection> sections = new ArrayList<>();
        for (JsonNode section : root.path("weeks").path(String.valueOf(week)).path("sections")) {
            String title = section.path("title").asText();
            List<String> paragraphs = new ArrayList<>();
            section.path("paragraphs").forEach(node -> paragraphs.add(node.asText()));
            String text = String.join("\n\n", paragraphs).strip();
            if (!title.isBlank() && !text.isBlank()) {
                sections.add(new WeeklySection(title, text));
            }
        }
        return sections;
    }

    /**
     * 取指定孕周的发育参数。
     *
     * @param week 孕周
     * @return 发育参数列表，缺少素材时返回空列表
     */
    public List<String> weeklyMeasurements(Integer week) {
        JsonNode root = growth();
        if (root == null || !GestationUtils.hasWeeklyContent(week)) {
            return List.of();
        }
        List<String> measurements = new ArrayList<>();
        for (JsonNode value : root.path("weeks").path(String.valueOf(week)).path("measurements")) {
            String text = value.asText();
            if (!text.isBlank()) {
                measurements.add(text);
            }
        }
        return measurements;
    }

    /** 取孕周变化中准妈妈或宝宝的本周概况。 */
    public String weeklyGrowth(String side, Integer week) {
        String title = "mother".equals(side) ? "准妈妈本周概况" : "胎宝宝本周概况";
        for (WeeklySection section : weeklySections(week)) {
            if (title.equals(section.title())) {
                return section.text();
            }
        }
        return null;
    }

    /** 读取食物资料。 */
    public JsonNode foods() {
        return resources.computeIfAbsent("pregnancy/food-content.json", this::read);
    }

    /** 从模块 classpath 读取内置 JSON 文件。 */
    private JsonNode read(String resource) {
        try (InputStream input = new ClassPathResource(resource).getInputStream()) {
            return objectMapper.readTree(input);
        } catch (IOException e) {
            log.error("读取孕期资料失败：{}", resource, e);
            return null;
        }
    }

    /**
     * 取产检种子
     *
     * @return 产检节点，缺失返回空数组节点
     */
    public JsonNode checkups() {
        JsonNode root = root();
        return root == null ? objectMapper.createArrayNode() : root.path("checkups");
    }

    /** 按稳定键查找产检参考资料，用户创建的产检没有关联资料。 */
    public JsonNode checkup(String seedKey) {
        if (seedKey != null) {
            for (JsonNode checkup : checkups()) {
                if (seedKey.equals(checkup.path("seedKey").asText())) {
                    return checkup;
                }
            }
        }
        return MissingNode.getInstance();
    }

    /**
     * 取待产包种子
     *
     * @return 待产包节点，缺失返回空对象
     */
    public JsonNode bag() {
        JsonNode root = root();
        return root == null ? objectMapper.createObjectNode() : root.path("bag");
    }

    /**
     * 根据归属和物品名称获取清单提供的介绍。
     *
     * @param category 物品分类
     * @param name 物品名称
     * @return 介绍文字，未收录时为空
     */
    public String bagIntroduction(String category, String name) {
        return bag().path("introductions").path(category).path(name).asText(null);
    }

    /** 查找物品图，按当前分类和名称匹配，支持家庭自行添加同名物品。 */
    public String bagImage(String category, String name) {
        for (JsonNode item : bag().path("items")) {
            if (item.path("category").asText().equals(category) && item.path("name").asText().equals(name)) {
                return item.path("imageUrl").asText(null);
            }
        }
        return null;
    }
}
