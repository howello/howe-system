package com.howe.pregnancy.util;

import com.howe.common.constant.ConfigConstants;
import com.howe.common.utils.ConfigUtils;
import com.howe.pregnancy.constant.PregnancyConstants;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 孕期配置读取
 *
 * <p>末次月经和预产期在「系统管理 &gt; 参数设置」维护，孕期任务使用内置默认值。
 * 这里统一封装键名与缺省值，业务代码不直接拼字符串。</p>
 *
 * @author howe
 */
public final class PregnancyConfig {

    /**
     * 工具类不允许实例化
     */
    private PregnancyConfig() {
    }

    /**
     * 读取实际配置的末次月经日期。
     *
     * @return 末次月经日期，未配置返回 null
     */
    public static LocalDate lastMenstrualPeriod() {
        return configuredDate(PregnancyConstants.CONFIG_LAST_MENSTRUAL_PERIOD);
    }

    /**
     * 读取孕周、产检和提醒共用的预产期。
     *
     * @return 生效的预产期，两项日期均无效时返回 null
     */
    public static LocalDate dueDate() {
        return dueDate(lastMenstrualPeriod());
    }

    /**
     * 优先使用手填预产期，留空或无效时按末次月经推算，不回写参数。
     *
     * @param lastMenstrualPeriod 已读取的末次月经日期，可为空
     * @return 生效的预产期，无法推算时返回 null
     */
    public static LocalDate dueDate(LocalDate lastMenstrualPeriod) {
        LocalDate configured = configuredDate(ConfigConstants.PREGNANCY_DUE_DATE);
        if (configured != null) {
            return configured;
        }
        return lastMenstrualPeriod == null ? null : lastMenstrualPeriod.plusDays(PregnancyConstants.GESTATION_DAYS_AT_DUE);
    }

    /** 读取 ISO 日期，空值和无效日期均按未配置处理。 */
    private static LocalDate configuredDate(String key) {
        String text = ConfigUtils.getString(key);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * 读取单文件字节上限
     *
     * @return 上限字节数，默认 50 MiB
     */
    public static long fileMaxBytes() {
        return 50 * 1024 * 1024;
    }

    /**
     * 读取每条记录的图片上限
     *
     * @return 上限张数，默认 20
     */
    public static int fileMaxPerOwner() {
        return 20;
    }

    /**
     * 读取未绑定与解绑文件的保留小时
     *
     * @return 小时数，默认 24
     */
    public static int fileRetainHours() {
        return 24;
    }

    /**
     * 读取导出构建窗口分钟数
     *
     * @return 分钟数，默认 120
     */
    public static int exportBuildWindowMinutes() {
        return 120;
    }

    /**
     * 读取导出 ZIP 下载期小时
     *
     * @return 小时数，默认 24
     */
    public static int exportReadyHours() {
        return 24;
    }

    /**
     * 读取任务自动尝试上限
     *
     * @return 上限，默认 3
     */
    public static int taskMaxAttempts() {
        return 3;
    }

    /**
     * 读取任务租约分钟数
     *
     * @return 分钟数，默认 5
     */
    public static int taskLeaseMinutes() {
        return 5;
    }

    /**
     * 读取提醒晚到窗口分钟数
     *
     * @return 分钟数，默认 120
     */
    public static int reminderLateMinutes() {
        return 120;
    }

    /**
     * 读取孕期企微机器人凭证
     *
     * @return 明文 key，未配置返回空串
     */
    public static String wecomKey() {
        return ConfigUtils.getString(ConfigConstants.PREGNANCY_WECOM_WEBHOOK_KEY);
    }

    /**
     * 读取孕期通知通道总开关
     *
     * @return 启用返回 true
     */
    public static boolean wecomEnabled() {
        return ConfigUtils.getBoolean(ConfigConstants.PREGNANCY_WECOM_ENABLED, false);
    }

    /**
     * 读取允许解析的商品页面域名
     *
     * <p>逗号分隔，仅匹配精确域名；空值表示关闭链接自动解析，
     * 仍然允许保存链接本身。</p>
     *
     * @return 域名列表，未配置返回空列表
     */
    public static java.util.List<String> productPageAllowedHosts() {
        String text = ConfigUtils.getString(PregnancyConstants.CONFIG_PRODUCT_PAGE_HOSTS);
        if (text == null || text.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(text.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .map(item -> item.toLowerCase(java.util.Locale.ROOT))
                .toList();
    }
}
