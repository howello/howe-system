package com.howe.pregnancy.service.impl;

import cn.hutool.core.util.StrUtil;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从单件商品分享中分离平台、原始链接、标题和淘口令，不执行分享页脚本。
 *
 * @author howe
 */
record BagShare(String url, String platform, String title, String token, String originalId, String skuId) {

    private static final Pattern LINK = Pattern.compile("https?://[\\x21-\\x7E]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN = Pattern.compile(
            "(?:[￥¥$₤€🔐]|[?&]tk=)([a-zA-Z0-9]{11})(?![a-zA-Z0-9])|^([a-zA-Z0-9]{11})$");
    private static final Pattern MONEY = Pattern.compile(
            "(?:[¥￥]|价格?[:：]?|到手)\\s*(\\d{1,10}(?:\\.\\d{1,2})?)(?![a-zA-Z\\d.])"
                    + "|(?<![\\d.])(\\d{1,10}(?:\\.\\d{1,2})?)\\s*元");
    private static final Pattern QUOTED = Pattern.compile("[「“]([^」”]{2,300})[」”]");
    private static final Pattern PRODUCT = Pattern.compile(
            "(?:https?:)?//(?:item\\.taobao\\.com/item|detail\\.tmall\\.com/item)\\.htm\\?[^\"'\\s<>]*?\\bid=(\\d{5,32})(?!\\d)");
    private static final Pattern SPEC = Pattern.compile(
            "(?i)(?<![.\\d])\\d{1,5}(?:\\.\\d+)?\\s*(?:ml|kg|g|l|cm|毫升|升|克|千克|片|抽|枚|只装|个装|支装)(?:\\s*[x×*]\\s*\\d+\\s*[包盒瓶袋罐支]?)?");

    /** 解析应用分享或单独的商品链接，去掉末尾操作说明和分享码。 */
    static BagShare parse(String text, String explicitUrl) {
        String input = StrUtil.trimToEmpty(text);
        Matcher link = LINK.matcher(input);
        String raw = StrUtil.isNotBlank(explicitUrl) ? explicitUrl.trim() : link.find() ? link.group() : null;
        String url = https(raw == null ? null : raw.replaceFirst("[.,;!>)\"']+$", ""));
        String platform = platform(url);
        Matcher code = TOKEN.matcher(input);
        String token = code.find() ? StrUtil.blankToDefault(code.group(1), code.group(2)) : null;
        if (token != null && token.matches("[0-9]{11}")) {
            token = null;
        }
        if (platform == null && (token != null || input.matches("(?s).*【(?:淘宝|天猫)】.*"))) {
            platform = "taobao";
        }
        String title = null;
        if (platform != null) {
            String clean = LINK.matcher(input).replaceAll(" ");
            clean = TOKEN.matcher(clean).replaceAll(" ").replaceAll("[￥¥$₤€🔐]", " ")
                    .replaceAll("【(?:淘宝|天猫|拼多多|京东)】", " ")
                    .replaceAll("(?i)(?<!\\w)[A-Z]{2}\\d{3,4}(?!\\w)", " ")
                    .replaceFirst("(?s)(点击链接|复制这条|复制后打开|打开淘宝|长按复制|或淘宝搜索|立即抢购).*", "")
                    .replaceAll("\\s+", " ").trim();
            Matcher quoted = QUOTED.matcher(clean);
            title = quoted.find() ? quoted.group(1) : clean;
            if (title.length() < 2 || title.length() > 120 || title.matches(".*(?:微信|电话|收件|地址|1[3-9]\\d{9}).*")) {
                title = null;
            }
        }
        String original = null;
        String sku = null;
        if ("taobao".equals(platform)) {
            original = param(url, "id|itemId");
            sku = param(url, "skuId");
        } else if ("pdd".equals(platform)) {
            original = param(url, "goods_id");
        } else if ("jd".equals(platform)) {
            Matcher path = Pattern.compile("/(\\d{5,32})\\.html$").matcher(URI.create(url).getPath());
            original = path.find() ? path.group(1) : param(url, "sku|skuId");
            sku = original;
        }
        return new BagShare(url, platform, title, token, original, sku);
    }

    /** 仅识别已知电商域名，避免子串命中仿冒域名。 */
    static String platform(String url) {
        if (https(url) == null) {
            return null;
        }
        String host = URI.create(url).getHost().toLowerCase(Locale.ROOT);
        if (host.matches("(.+\\.)?(taobao\\.com|tmall\\.com|tb\\.cn)")) {
            return "taobao";
        }
        if (host.matches("(.+\\.)?(jd\\.com|jd\\.hk|3\\.cn)")) {
            return "jd";
        }
        return host.matches("(.+\\.)?(yangkeduo\\.com|pinduoduo\\.com|pdd\\.cn)") ? "pdd" : null;
    }

    /** 统一协议相对地址，拒绝凭据、非标准端口和无效链接。 */
    static String https(String url) {
        if (StrUtil.isBlank(url) || url.length() > 2048) {
            return null;
        }
        try {
            String normalized = url.startsWith("//") ? "https:" + url : url.replaceFirst("(?i)^http://", "https://");
            URI uri = URI.create(normalized);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                    && normalized.length() <= 2048 ? normalized : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /** 只读数字商品标识。 */
    private static String param(String url, String names) {
        if (url == null) {
            return null;
        }
        String query = URI.create(url).getRawQuery();
        Matcher matcher = Pattern.compile("(?i)(?:^|&)(?:" + names + ")=(\\d{1,32})(?:&|$)")
                .matcher(StrUtil.nullToEmpty(query));
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 从淘宝短链落地内容中只摘取明确的商品 ID，多个不同商品不自动确认。 */
    static String landingId(String content) {
        Matcher matcher = PRODUCT.matcher(content.replace("\\/", "/").replace("&amp;", "&"));
        String id = null;
        while (matcher.find()) {
            if (id != null && !id.equals(matcher.group(1))) {
                return null;
            }
            id = matcher.group(1);
        }
        return id;
    }

    /** 仅取明确的单一报价，跳过预算、区间价、优惠券和多价文案。 */
    static String price(String text) {
        if (text == null || text.matches("(?s).*(预算|以内|以下|左右|券|满减|满\\d+|原价|元起|[0-9]\\s*[-~至]\\s*[0-9]).*")) {
            return null;
        }
        Matcher matcher = MONEY.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        String value = StrUtil.blankToDefault(matcher.group(1), matcher.group(2));
        return matcher.find() ? null : value;
    }

    /** 模型不可用时只用简短的商品描述，不发送整段聊天内容。 */
    static String simpleName(String text) {
        if (StrUtil.isBlank(text) || text.length() > 60 || text.matches("(?s).*(电话|微信|地址|收件|\\d{8}|@|[\\r\\n]).*")) {
            return null;
        }
        String name = MONEY.matcher(text).replaceAll("").replaceFirst("^(?:我)?(?:想要|想买|要买|打算买|需要|准备买)(?:一?个)?", "")
                .replaceFirst("^(?:给)?(?:宝宝|新生儿)用的", "").replaceFirst("[，,。 ]+$", "").trim();
        return name.matches("[\\p{IsHan}a-zA-Z0-9. ×*+-]{2,32}") ? name : null;
    }

    /** 识别标题中的容量或包装规格，不用作待购买数量。 */
    static String specification(String title) {
        Matcher matcher = SPEC.matcher(StrUtil.nullToEmpty(title));
        return matcher.find() ? matcher.group() : null;
    }
}
