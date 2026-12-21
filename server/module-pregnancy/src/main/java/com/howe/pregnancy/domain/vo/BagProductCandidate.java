package com.howe.pregnancy.domain.vo;

import com.howe.pregnancy.domain.dto.BagProduct;

/**
 * 待用户确认的商品及其参考报价。仅原平台商品 ID 相同的详情可自动匹配。
 *
 * @author howe
 */
public record BagProductCandidate(BagProduct product, String imageUrl, String sourceUrl,
                                  String referencePrice, boolean exact) {
}
