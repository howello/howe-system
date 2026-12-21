package com.howe.pregnancy.domain.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 单件物品的商品快照。原链接标识与服务商返回的商品标识分开保留。
 *
 * @author howe
 */
public record BagProduct(
        @Size(max = 32) String platform,
        @Size(max = 300) String title,
        @Size(max = 200) String specification,
        @Pattern(regexp = "[0-9]{1,32}") String originalId,
        @Pattern(regexp = "[0-9]{1,32}") String skuId,
        @Size(max = 32) String provider,
        @Size(max = 256) String providerId,
        @Size(max = 160) String shop,
        @Size(max = 32) String priceSource,
        @Size(max = 40) String quotedAt) {
}
