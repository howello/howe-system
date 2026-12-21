package com.howe.pregnancy.domain.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 单平台候选查询，只传商品相关字段，不接收原图。
 *
 * @author howe
 */
public record BagProductQuery(
        @NotNull @Pattern(regexp = "taobao|jd|pdd") String platform,
        @Size(max = 300) String title,
        @Size(max = 200) String name,
        @Size(max = 200) String brand,
        @Size(max = 200) String specification,
        @Size(max = 2048) String sourceUrl,
        @Pattern(regexp = "[0-9]{1,32}") String originalId,
        @Pattern(regexp = "[a-zA-Z0-9]{11}") String token) {
}
