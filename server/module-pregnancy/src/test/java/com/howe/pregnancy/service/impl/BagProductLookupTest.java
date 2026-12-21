package com.howe.pregnancy.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.howe.pregnancy.domain.dto.BagProductQuery;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 固定商品接口响应测试，不调用外部服务或读取真实凭据。 */
class BagProductLookupTest {

    /** 分享文字和短链分离，保留容量，去掉平台标签、分享码和使用说明。 */
    @Test
    void shareText() {
        String url = "https://e.tb.cn/h.example?tk=A1B2C3D4E5F";
        String title = "海天0金标蚝油1.05kg大瓶挤挤装";
        BagShare share = BagShare.parse("【淘宝】" + url + " HU287 " + title + "\n点击链接直接打开", null);
        assertEquals("taobao", share.platform());
        assertEquals(url, share.url());
        assertEquals(title, share.title());
        assertEquals("A1B2C3D4E5F", share.token());
        assertEquals("1.05kg", BagShare.specification(share.title()));
        assertEquals("A1B2C3D4E5F", BagShare.parse("￥A1B2C3D4E5F￥", null).token());
        assertNull(BagShare.parse("新生儿玻璃奶瓶", null).platform());
    }

    /** 防止把非商品页、仿冒域名或多个不同商品标识当成原款。 */
    @Test
    void originalIds() {
        String url = "https://item.taobao.com/item.htm?id=12345678";
        assertEquals("12345678", BagShare.landingId("var target = '" + url + "'"));
        assertNull(BagShare.landingId(url + " " + url + "9"));
        assertEquals("639184", BagShare.parse(null, url + "&skuId=639184").skuId());
        assertEquals("258730", BagShare.parse("https://item.jd.com/258730.html", null).originalId());
        assertEquals("12345", BagShare.parse("https://mobile.yangkeduo.com/goods.html?goods_id=12345", null).originalId());
        assertNull(BagShare.platform("https://taobao.com.example.org/item.htm?id=12345678"));
        assertNull(BagShare.https("https://demo@item.taobao.com/"));
        assertNull(BagProductImages.allowedUrl("https://img.alicdn.com.example.org/foo.png"));
        assertEquals("https://img.alicdn.com/foo.png", BagProductImages.allowedUrl("//img.alicdn.com/foo.png"));
    }

    /** 聚推客价格单位为元，推广标识不自动判定为原商品。 */
    @Test
    void jutuikeSearchUsesTitle() {
        BagProductApi api = new Stub() {
            @Override
            JSONObject search(String platform, String keyword) {
                assertEquals("海天0金标蚝油1.05kg大瓶挤挤装", keyword);
                return JSON.parseObject("""
                        {"code":1,"data":[{"goodsName":"海天0金标蚝油1.05kg大瓶挤挤装","price":18.9,
                        "goodsThumbUrl":"//img.alicdn.com/a.jpg","goodsId":"opaque","marketPrice":30}]}
                        """);
            }
        };
        var results = new BagProductLookup(api).find(new BagProductQuery(
                "taobao", "海天0金标蚝油1.05kg大瓶挤挤装", "蚝油", "海天", "1.05kg", null, "123", null));
        assertEquals(1, results.size());
        var item = results.get(0);
        assertFalse(item.exact());
        assertEquals("18.90", item.referencePrice());
        assertEquals("opaque", item.product().providerId());
        assertEquals("https://img.alicdn.com/a.jpg", item.imageUrl());
        assertNull(item.product().originalId());
    }

    /** 首选源故障时改用源头淘，按分转换本地库金额并过滤无关项。 */
    @Test
    void fallbackOnError() {
        BagProductApi api = new Stub() {
            @Override
            JSONObject search(String platform, String keyword) {
                throw new IllegalStateException("不可用");
            }

            @Override
            JSONObject goods(String platform, String keyword) {
                return JSON.parseObject("""
                        {"items":[{"platform":"tb","title":"湿巾","price_final":99},
                        {"platform":"tb","title":"贝亲奶瓶刷","price_final":399},
                        {"platform":"tb","title":"贝亲奶瓶240ml","price_final":4999},
                        {"platform":"tb","title":"贝亲奶瓶160ml","price_final":1890,"item_id":"123"}]}
                        """);
            }
        };
        var results = new BagProductLookup(api).find(new BagProductQuery(
                "taobao", null, "奶瓶", "贝亲", "160ml", null, null, null));
        assertEquals(1, results.size());
        assertEquals("18.90", results.get(0).referencePrice());
        assertEquals("yuantoutao", results.get(0).product().provider());
        assertFalse(results.get(0).exact());
    }

    /** 只接受原平台、原始数字 ID 均一致的详情。 */
    @Test
    void exactDetail() {
        BagProductApi api = new Stub() {
            @Override
            JSONObject detail(String platform, String id) {
                return JSON.parseObject("""
                        {"item":{"platform":"pdd","platform_item_id":"123","title":"贝亲奶瓶","price_final":1080}}
                        """);
            }
        };
        var lookup = new BagProductLookup(api);
        var results = lookup.find(new BagProductQuery("pdd", null, null, null, null, null, "123", null));
        assertTrue(results.get(0).exact());
        assertEquals("10.80", results.get(0).referencePrice());
        assertTrue(lookup.find(new BagProductQuery("pdd", null, null, null, null, null, "124", null)).isEmpty());
        assertTrue(lookup.find(new BagProductQuery("jd", null, null, null, null, null, "123", null)).isEmpty());
    }

    /** 拼多多直查按元返回，价格空缺不猜测标价。 */
    @Test
    void realTimePrices() {
        BagProductApi api = new Stub() {
            @Override
            JSONObject goods(String platform, String keyword) {
                return JSON.parseObject("""
                        {"goods":[{"title":"新生儿奶瓶","goods_id":312,"price":23.90},
                        {"title":"宝宝奶瓶","goods_sign":"x","price":0,"normal_price":99}]}
                        """);
            }
        };
        var results = new BagProductLookup(api).find(new BagProductQuery(
                "pdd", null, "奶瓶", null, null, null, null, null));
        assertEquals("23.90", results.get(0).referencePrice());
        assertNull(results.get(1).referencePrice());
    }

    /** 默认关闭所有外部调用。 */
    private static class Stub extends BagProductApi {
        @Override
        JSONObject search(String platform, String keyword) {
            return null;
        }

        @Override
        JSONObject goods(String platform, String keyword) {
            return null;
        }

        @Override
        JSONObject convert(String share) {
            return null;
        }

        @Override
        JSONObject detail(String platform, String id) {
            return null;
        }
    }
}
