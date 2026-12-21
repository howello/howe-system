package com.howe.pregnancy.service.impl;

import com.alibaba.fastjson2.JSON;
import com.howe.ai.api.AiClient;
import com.howe.ai.api.dto.AiChatResult;
import com.howe.pregnancy.domain.dto.BagItemIdentifyBody;
import com.howe.pregnancy.service.IPregFileService;
import com.howe.pregnancy.util.PregnancyAccessGuard;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 使用模拟网关与临时图片验证草稿合并，不读取本机文件或发起外部请求。 */
class BagIdentificationTest {

    /** 模拟固定商品 ID 及网关输出。 */
    private PregBagIdentifyServiceImpl service(String output) {
        PregnancyAccessGuard access = new PregnancyAccessGuard(null, null) {
            @Override
            public Set<String> requireWritable() {
                return Set.of();
            }
        };
        ProductPageParser parser = new ProductPageParser() {
            @Override
            String taobaoId(String url) {
                return url == null ? null : "12345678";
            }

            @Override
            public ProductPageInfo parse(String url) {
                return null;
            }
        };
        AiClient ai = (AiClient) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{AiClient.class},
                (proxy, method, args) -> output == null ? null
                        : AiChatResult.builder().structured(JSON.parseObject(output)).build());
        IPregFileService files = (IPregFileService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{IPregFileService.class}, (proxy, method, args) ->
                        new IPregFileService.IdentifyImage(new byte[]{1, 2, 3}, "image/jpeg"));
        return new PregBagIdentifyServiceImpl(access, files, parser, ai, null);
    }

    /** 包装件数、容量不得当成计划购买量和价格，保留原始链接与短名称。 */
    @Test
    void shareWithMisreadNumbers() {
        String url = "https://e.tb.cn/h.abc?tk=A1B2C3D4E5F";
        var input = new BagItemIdentifyBody();
        input.setText("【淘宝】" + url + " HU287 宝宝棉柔巾80抽");
        var draft = service("""
                {"name":"棉柔巾","category":"BABY","quantity":"80","unit":"抽","referencePrice":"80"}
                """).identify(input);
        assertEquals("棉柔巾", draft.getName());
        assertEquals("宝宝棉柔巾80抽", draft.getProduct().title());
        assertEquals("80抽", draft.getProduct().specification());
        assertEquals("12345678", draft.getProduct().originalId());
        assertEquals(url, draft.getSourceUrl());
        assertNull(draft.getQuantity());
        assertNull(draft.getReferencePrice());
    }

    /** 纯图片输入的明确标价可供确认。 */
    @Test
    void visionPrice() {
        var input = new BagItemIdentifyBody();
        input.setImageFileId("12345678");
        var draft = service("""
                {"name":"玻璃奶瓶","specification":"160ml","referencePrice":"29.9"}
                """).identify(input);
        assertEquals("29.90", draft.getReferencePrice());
        assertEquals("image", draft.getProduct().priceSource());
        assertNotNull(draft.getProduct().quotedAt());
    }

    /** 无模型输出时可降级提取短关键词和唯一标价，不采纳预算或多价格。 */
    @Test
    void textWithoutAi() {
        var input = new BagItemIdentifyBody();
        input.setText("想买个新生儿用的玻璃奶瓶，¥39.9");
        var draft = service(null).identify(input);
        assertEquals("玻璃奶瓶", draft.getName());
        assertEquals("39.90", draft.getReferencePrice());
        assertEquals("text", draft.getProduct().priceSource());
        assertNull(BagShare.price("预算 50 元"));
        assertNull(BagShare.price("¥18.9 会员 ¥10.9"));
        assertNull(BagShare.price("1.05kg"));
        assertNull(BagShare.simpleName("请联系 13800000000"));
    }
}
