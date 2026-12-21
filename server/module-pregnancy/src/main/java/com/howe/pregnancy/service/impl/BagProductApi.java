package com.howe.pregnancy.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.howe.common.constant.ConfigConstants;
import com.howe.common.utils.ConfigUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 两个商品数据源的只读 HTTP 调用。固定主机、禁用重定向，不记录请求体或凭据。
 *
 * @author howe
 */
@Slf4j
@Component
class BagProductApi {

    private static final String JTK = "https://api.act.jutuike.com/union/";
    private static final String YTT = "https://api.yuantoutao.com/v1/cps/";
    private static final int MAX_BYTES = 512 * 1024;

    /** 聚推客解析分享。 */
    JSONObject convert(String share) {
        String pubId = ConfigUtils.getString(ConfigConstants.PREGNANCY_BAG_JUTUIKE);
        return pubId.isBlank() ? null : request(HttpRequest.post(JTK + "wn_convert")
                .form("pub_id", pubId).form("content", share));
    }

    /** 聚推客按平台检索。 */
    JSONObject search(String platform, String keyword) {
        String pubId = ConfigUtils.getString(ConfigConstants.PREGNANCY_BAG_JUTUIKE);
        return pubId.isBlank() ? null : request(HttpRequest.post(JTK + "search")
                .form("pub_id", pubId).form("sid", "pregbag").form("source", platform)
                .form("keyword", keyword).form("page", 1).form("pageSize", 8));
    }

    /** 源头淘本地库按平台原始标识查询详情。 */
    JSONObject detail(String platform, String id) {
        String key = ConfigUtils.getString(ConfigConstants.PREGNANCY_BAG_YUANTOUTAO);
        if (key.isBlank() || !id.matches("[0-9]{1,32}")) {
            return null;
        }
        return request(HttpRequest.get(YTT + "local/goods/" + code(platform) + "/" + id)
                .header("X-API-Key", key));
    }

    /** 源头淘实时查询拼多多和京东，淘宝使用本地商品库。 */
    JSONObject goods(String platform, String keyword) {
        String key = ConfigUtils.getString(ConfigConstants.PREGNANCY_BAG_YUANTOUTAO);
        if (key.isBlank()) {
            return null;
        }
        HttpRequest query = "taobao".equals(platform)
                ? HttpRequest.get(YTT + "local/goods").form("platform", "tb")
                : HttpRequest.get(YTT + code(platform) + "/goods");
        return request(query.header("X-API-Key", key).form("q", keyword).form("page_size", 8));
    }

    /** 转为源头淘平台编码。 */
    private String code(String platform) {
        return switch (platform) {
            case "jd", "pdd" -> platform;
            case "taobao" -> "tb";
            default -> throw new IllegalArgumentException("不支持的平台");
        };
    }

    /** 单次调用控制体积及超时时间，任一来源失败不阻断手动保存。 */
    private JSONObject request(HttpRequest request) {
        try (HttpResponse response = request.disableCookie().setFollowRedirects(false)
                .timeout(2400).executeAsync()) {
            if (response.getStatus() != 200) {
                return null;
            }
            byte[] bytes = response.bodyStream().readNBytes(MAX_BYTES + 1);
            return bytes.length > MAX_BYTES || bytes.length == 0 ? null : JSON.parseObject(bytes);
        } catch (IOException | RuntimeException e) {
            log.debug("待产包商品接口不可用：{}", e.getClass().getSimpleName());
            return null;
        }
    }
}
