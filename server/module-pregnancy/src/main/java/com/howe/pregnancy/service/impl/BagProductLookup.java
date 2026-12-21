package com.howe.pregnancy.service.impl;

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.howe.pregnancy.domain.dto.BagProduct;
import com.howe.pregnancy.domain.dto.BagProductQuery;
import com.howe.pregnancy.domain.vo.BagProductCandidate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 先查原商品，未命中再按关键词找候选。各平台独立返回，不把搜索排名当作同款证明。
 *
 * @author howe
 */
@Slf4j
@Component
@RequiredArgsConstructor
class BagProductLookup {

    private final BagProductApi api;

    /** 按原 ID、分享、标题和短关键词逐级查询。 */
    List<BagProductCandidate> find(BagProductQuery query) {
        String platform = query.platform();
        String id = query.originalId();
        if (id != null) {
            List<BagProductCandidate> detail = attempt(query, () -> api.detail(platform, id), "detail", "");
            if (!detail.isEmpty()) {
                return detail;
            }
        }
        String title = keyword(query.title());
        String name = keyword(query.name());
        String brand = keyword(query.brand());
        String shortName = name.isEmpty() || name.contains(brand) ? name : brand + name;
        String keyword = title.isEmpty() ? shortName : title;
        String share = platform.equals(BagShare.platform(query.sourceUrl())) ? query.sourceUrl() : null;
        if (share == null && "taobao".equals(platform) && query.token() != null) {
            share = "￥" + query.token() + "￥";
        }
        if (share != null && (keyword.isBlank() || !"taobao".equals(platform))) {
            String content = share;
            List<BagProductCandidate> direct = attempt(query, () -> api.convert(content), "convert", keyword);
            if (!direct.isEmpty()) {
                return direct;
            }
        }
        if (keyword.isBlank()) {
            if ("taobao".equals(platform) && query.token() != null && query.sourceUrl() != null) {
                return attempt(query, () -> api.convert("￥" + query.token() + "￥"), "convert", "");
            }
            return List.of();
        }
        boolean pdd = "pdd".equals(platform);
        List<BagProductCandidate> matches = search(query, keyword, pdd);
        if (matches.isEmpty()) {
            matches = search(query, keyword, !pdd);
        }
        if (matches.isEmpty() && !shortName.isBlank() && !shortName.equals(keyword)) {
            matches = search(query, shortName, pdd);
            if (matches.isEmpty()) {
                matches = search(query, shortName, !pdd);
            }
        }
        return matches;
    }

    /** 按来源派发搜索。 */
    private List<BagProductCandidate> search(BagProductQuery query, String term, boolean ytt) {
        return ytt ? attempt(query, () -> api.goods(query.platform(), term), "goods", term)
                : attempt(query, () -> api.search(query.platform(), term), "search", term);
    }

    /** 兼容空数据、服务降级与不同的列表字段，一个来源异常继续使用另一个来源。 */
    private List<BagProductCandidate> attempt(BagProductQuery query, Supplier<JSONObject> request,
                                               String kind, String term) {
        try {
            JSONObject result = request.get();
            if (result == null || result.getBooleanValue("degraded")) {
                return List.of();
            }
            boolean jtk = "convert".equals(kind) || "search".equals(kind);
            if (jtk && result.getIntValue("code") != 1) {
                return List.of();
            }
            boolean local = "detail".equals(kind) || (!jtk && "taobao".equals(query.platform()));
            JSONArray rows = switch (kind) {
                case "convert" -> JSONArray.of(result.getJSONObject("data"));
                case "detail" -> JSONArray.of(result.getJSONObject("item"));
                case "search" -> result.getJSONArray("data");
                default -> result.getJSONArray(local ? "items" : "goods");
            };
            List<BagProductCandidate> matches = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; rows != null && i < Math.min(8, rows.size()); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (row == null || !matchesPlatform(query.platform(), row, jtk)) {
                    continue;
                }
                BagProductCandidate candidate = map(query, row, jtk, local);
                String title = candidate.product().title();
                if (StrUtil.isBlank(title) || ("detail".equals(kind) && !candidate.exact())) {
                    continue;
                }
                if (candidate.exact() && !compatibleSpec(query.specification(), title)) {
                    continue;
                }
                if (candidate.exact()) {
                    return List.of(candidate);
                }
                if (relevant(term, title, query.specification()) && seen.add(title + candidate.product().shop())) {
                    matches.add(candidate);
                }
            }
            return matches.stream().limit(3).toList();
        } catch (RuntimeException e) {
            log.debug("商品查询结果格式异常：{}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** 对服务商明确返回的平台做交叉校验。 */
    private boolean matchesPlatform(String platform, JSONObject row, boolean jtk) {
        String actual = row.getString(jtk ? "source" : "platform");
        return StrUtil.isBlank(actual) || platform.equals(actual)
                || ("taobao".equals(platform) && ("tb".equals(actual) || "tmall".equals(actual)));
    }

    /** 统一价格为元。聚推客 ID 可能是推广标识，不能用于自动确认。 */
    private BagProductCandidate map(BagProductQuery q, JSONObject row, boolean jtk, boolean local) {
        String platform = q.platform();
        String provider = jtk ? "jutuike" : "yuantoutao";
        String title = field(row, 300, jtk ? "goodsName" : "title");
        String shop = field(row, 160, jtk ? "shopName" : "shop_name");
        String image = field(row, 2048, jtk ? "goodsThumbUrl" : local ? "image" : "pict_url",
                "image_url", "image");
        String providerId = jtk ? field(row, 256, "goodsId")
                : field(row, 256, "platform_item_id", "item_id", "sku_id", "goods_id", "goods_sign");
        String original = jtk ? null : field(row, 32, "platform_item_id", local ? "item_id"
                : "jd".equals(platform) ? "sku_id" : "goods_id");
        if (original != null && !original.matches("[0-9]{1,32}")) {
            original = null;
        }
        String url = BagShare.https(field(row, 2048, "detail_url", "goods_url"));
        if (!platform.equals(BagShare.platform(url))) {
            url = null;
        }
        boolean exact = original != null && original.equals(q.originalId());
        String price = price(local ? row.getString("price_final") : field(row, 24, "price", "jd_price"), local);
        BagProduct product = new BagProduct(platform, title, BagShare.specification(title),
                original, "jd".equals(platform) ? original : null, provider, providerId, shop,
                price == null ? null : provider, price == null ? null : Instant.now().toString());
        return new BagProductCandidate(product, BagProductImages.allowedUrl(image), url, price, exact);
    }

    /** 获取第一个可用字段，超长值不回传客户端。 */
    private String field(JSONObject row, int max, String... keys) {
        for (String key : keys) {
            String value = StrUtil.trimToEmpty(row.getString(key));
            if (!value.isEmpty() && value.length() <= max) {
                return value;
            }
        }
        return null;
    }

    /** 本地库用分，其余用元，未标价和异常价格留空。 */
    private String price(String value, boolean cents) {
        if (value == null || !value.matches(cents ? "\\d{1,12}" : "\\d{1,10}(?:\\.\\d{1,2}0*)?")) {
            return null;
        }
        BigDecimal amount = new BigDecimal(value).movePointLeft(cents ? 2 : 0);
        return amount.signum() > 0 ? amount.setScale(2).toPlainString() : null;
    }

    /** 拒绝链接、联系信息等非商品关键词。 */
    private String keyword(String input) {
        String value = StrUtil.trimToEmpty(input);
        return value.length() > 120 || value.matches("(?is).*(https?://|微信|地址|电话|1[3-9]\\d{9}|@).*")
                ? "" : value;
    }

    /** 剔除关键词无关、明显规格冲突和常见配件。 */
    private boolean relevant(String term, String title, String specification) {
        if (term.isBlank()) {
            return true;
        }
        String needle = compact(term);
        String actual = compact(title);
        if (needle.length() < 2 || (needle.contains("奶瓶") && !needle.contains("刷")
                && !needle.contains("清洗") && actual.matches(".*奶瓶(刷|清洗剂|消毒柜).*"))) {
            return false;
        }
        if (!compatibleSpec(StrUtil.blankToDefault(specification, term), title)) {
            return false;
        }
        int hits = 0;
        for (int i = 1; i < needle.length(); i++) {
            if (actual.contains(needle.substring(i - 1, i + 1))) {
                hits++;
            }
        }
        return hits * 2 >= needle.length() - 1;
    }

    /** 同一商品也可能有多个规格，已有明显冲突时不自动采用。 */
    private boolean compatibleSpec(String specification, String title) {
        String spec = BagShare.specification(specification);
        String found = BagShare.specification(title);
        if (spec == null || found == null) {
            return true;
        }
        String normalized = spec.toLowerCase(Locale.ROOT).replaceAll("\\s", "");
        String value = title.toLowerCase(Locale.ROOT).replaceAll("\\s", "");
        return java.util.regex.Pattern.compile("(?<![\\d.])" + java.util.regex.Pattern.quote(normalized))
                .matcher(value).find();
    }

    /** 去掉标点，保留品牌、中文与数字。 */
    private String compact(String input) {
        return input.toLowerCase(Locale.ROOT).replaceAll("[^\\p{IsHan}a-z0-9]", "");
    }
}
