package com.howe.pregnancy.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.howe.common.utils.http.RemoteFileGuard;
import com.howe.pregnancy.util.PregnancyConfig;
import com.howe.pregnancy.util.PregnancyException;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * 商品页面受限解析
 *
 * <p>淘宝固定短链只提取目标商品 ID。其余仅解析参数配置
 * {@code pregnancy.bag.productHosts} 白名单内的 HTTPS 商品页，
 * 抓取标题、价格、主图与品牌等结构化信息。禁止自动跟随重定向；每一跳都重新
 * 校验协议、域名与公网解析。只接收 HTML，限制响应体大小，不发送 Cookie 或凭据。</p>
 *
 * @author howe
 */
@Slf4j
@Component
public class ProductPageParser {

    /** 单页响应体上限：512 KiB */
    private static final int MAX_BODY_BYTES = 512 * 1024;

    /** 最多跟随两跳重定向 */
    private static final int MAX_REDIRECTS = 2;

    /** DNS / 连接 / 读取超时毫秒 */
    private static final int TIMEOUT_MS = 4000;

    /** 商品页解析结果 */
    public record ProductPageInfo(String name, String price, String imageUrl, String brand, String host) {
    }

    /** 淘宝分享短链仅访问固定域名的单个公开落地页，不跟随跳转、不执行脚本。 */
    String taobaoId(String url) {
        if (url == null || !url.matches("https://[em]\\.tb\\.cn/h\\.[A-Za-z0-9_-]+(?:\\?[^#]*)?")) {
            return null;
        }
        try {
            ParsedResponse response = fetch(RemoteFileGuard.validate(url));
            return response == null ? null : BagShare.landingId(
                    response.location != null ? response.location : response.html);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 解析商品页面
     *
     * @param url 用户粘贴的链接
     * @return 页面结构化信息；不在白名单或解析失败返回 null
     */
    public ProductPageInfo parse(String url) {
        List<String> allowedHosts = PregnancyConfig.productPageAllowedHosts();
        if (allowedHosts.isEmpty() || StrUtil.isBlank(url)) {
            return null;
        }
        URI current;
        try {
            current = RemoteFileGuard.validate(url);
        } catch (RuntimeException e) {
            return null;
        }
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!hostAllowed(current.getHost(), allowedHosts)) {
                    return null;
                }
                RemoteFileGuard.requirePublicHost(current.getHost());
                ParsedResponse response = fetch(current);
                if (response == null) {
                    return null;
                }
                if (response.location != null) {
                    current = RemoteFileGuard.validate(current.resolve(response.location).toString());
                    continue;
                }
                if (response.html == null) {
                    return null;
                }
                return extract(response.html, current.getHost());
            }
        } catch (RuntimeException e) {
            log.debug("商品页面解析失败：{}", e.getClass().getSimpleName());
        }
        return null;
    }

    /**
     * 精确域名匹配
     *
     * @param host         实际主机
     * @param allowedHosts 白名单
     * @return 命中返回 true
     */
    private boolean hostAllowed(String host, List<String> allowedHosts) {
        if (host == null) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        return allowedHosts.stream().anyMatch(normalized::equals);
    }

    /**
     * 执行单次请求，只收 HTML 并限制读取字节
     *
     * @param uri 目标地址
     * @return 响应；非 HTML 或非成功返回 null
     */
    private ParsedResponse fetch(URI uri) {
        try (HttpResponse response = HttpRequest.get(uri.toString())
                .header(Header.USER_AGENT, "HowePregnancyBot/1.0")
                .header(Header.ACCEPT, "text/html,application/xhtml+xml")
                .disableCookie()
                .setFollowRedirects(false)
                .timeout(TIMEOUT_MS)
                .executeAsync()) {
            int status = response.getStatus();
            if (status >= 300 && status < 400) {
                String location = response.header(Header.LOCATION);
                return StrUtil.isBlank(location) ? null : new ParsedResponse(null, location);
            }
            if (status < 200 || status >= 300) {
                return null;
            }
            String contentType = response.header(Header.CONTENT_TYPE);
            if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("text/html")) {
                return null;
            }
            byte[] body = readBounded(response.bodyStream(), MAX_BODY_BYTES);
            if (body == null) {
                return null;
            }
            return new ParsedResponse(new String(body, java.nio.charset.StandardCharsets.UTF_8), null);
        } catch (IOException | RuntimeException e) {
            log.debug("商品页面请求失败：{}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 有界读取响应流
     *
     * @param input    输入流
     * @param maxBytes 上限
     * @return 字节；超限返回 null
     * @throws IOException 读取失败
     */
    private byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        if (input == null) {
            return null;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > maxBytes) {
                return null;
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    /**
     * 从 HTML 提取商品字段
     *
     * @param html 页面
     * @param host 主机名，作为购买渠道
     * @return 解析结果；没有可用名称返回 null
     */
    private ProductPageInfo extract(String html, String host) {
        Document document = Jsoup.parse(html);
        String name = null;
        String price = null;
        String imageUrl = null;
        String brand = null;

        for (Element element : document.select("script[type=application/ld+json]")) {
            String json = element.data();
            if (StrUtil.isBlank(json) || !json.contains("\"Product\"")) {
                continue;
            }
            try {
                com.alibaba.fastjson2.JSONObject root = com.alibaba.fastjson2.JSON.parseObject(json);
                if (root != null && "Product".equals(root.getString("@type"))) {
                    name = firstText(name, root.getString("name"));
                    brand = firstText(brand, brandName(root.get("brand")));
                    price = firstText(price, priceText(root.get("offers")));
                    imageUrl = firstText(imageUrl, imageText(root.get("image")));
                }
            } catch (RuntimeException ignored) {
                // 页面 JSON-LD 不规范时继续走 Open Graph 兜底
            }
        }
        if (name == null) {
            name = meta(document, "og:title");
        }
        if (name == null) {
            name = document.title();
        }
        price = firstText(price, meta(document, "product:price:amount"));
        price = firstText(price, meta(document, "og:price:amount"));
        imageUrl = firstText(imageUrl, meta(document, "og:image"));
        brand = firstText(brand, meta(document, "product:brand"));
        return StrUtil.isBlank(name) || name.matches(".*(登录|验证|访问受限|页面不存在|安全检查).*") ? null : new ProductPageInfo(
                trim(name, 200), normalizePrice(price), trim(imageUrl, 2048),
                trim(brand, 200), host);
    }

    /**
     * 读取 Open Graph 或商品元数据
     *
     * @param document 页面
     * @param property 属性名
     * @return 内容，缺失返回 null
     */
    private String meta(Document document, String property) {
        Element element = document.selectFirst("meta[property=" + property + "]");
        if (element == null) {
            element = document.selectFirst("meta[name=" + property + "]");
        }
        return element == null ? null : element.attr("content");
    }

    /**
     * 取品牌名称
     *
     * @param brand JSON-LD brand 字段
     * @return 品牌名，缺失返回 null
     */
    private String brandName(Object brand) {
        if (brand instanceof com.alibaba.fastjson2.JSONObject object) {
            return object.getString("name");
        }
        return brand instanceof String text ? text : null;
    }

    /**
     * 取报价文本
     *
     * @param offers JSON-LD offers 字段
     * @return 价格文本，缺失返回 null
     */
    private String priceText(Object offers) {
        if (offers instanceof com.alibaba.fastjson2.JSONArray array && !array.isEmpty()) {
            return priceText(array.get(0));
        }
        if (offers instanceof com.alibaba.fastjson2.JSONObject object) {
            Object price = object.get("price");
            return price == null ? null : String.valueOf(price);
        }
        return offers instanceof String text ? text : null;
    }

    /**
     * 取图片地址
     *
     * @param image JSON-LD image 字段
     * @return 图片地址，缺失返回 null
     */
    private String imageText(Object image) {
        if (image instanceof com.alibaba.fastjson2.JSONArray array && !array.isEmpty()) {
            return imageText(array.get(0));
        }
        return image instanceof String text ? text : null;
    }

    /**
     * 规范化价格文本
     *
     * @param text 原始价格
     * @return 两位小数文本；无法解析返回 null
     */
    private String normalizePrice(String text) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        String cleaned = text.replaceAll("[^0-9.]", "");
        if (cleaned.isEmpty() || cleaned.length() > 16) {
            return null;
        }
        try {
            BigDecimal amount = new BigDecimal(cleaned);
            if (amount.signum() < 0 || amount.compareTo(new BigDecimal("9999999999.99")) > 0) {
                return null;
            }
            return amount.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 取第一个非空值
     *
     * @param current 已有值
     * @param next    候选值
     * @return 结果
     */
    private String firstText(String current, String next) {
        return current != null && !current.isBlank() ? current : (StrUtil.isBlank(next) ? null : next);
    }

    /**
     * 截断文本
     *
     * @param text 原文
     * @param max  上限
     * @return 截断结果
     */
    private String trim(String text, int max) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        String value = text.trim();
        return value.length() > max ? value.substring(0, max) : value;
    }

    /**
     * 一次请求结果
     *
     * @param html     响应正文
     * @param location 重定向地址
     */
    private record ParsedResponse(String html, String location) {
    }

    /**
     * 对外暴露校验失败提示，避免在控制器重复拼文案
     *
     * @return 异常实例
     */
    public static PregnancyException disabled() {
        return PregnancyException.invalid("商品页自动解析未启用，链接将只保存不抓取");
    }
}
