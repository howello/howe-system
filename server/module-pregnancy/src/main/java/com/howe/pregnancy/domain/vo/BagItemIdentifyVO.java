package com.howe.pregnancy.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

/**
 * 待产包物品识别结果
 *
 * <p>所有字段都可为空；前端只回填空字段或用户选中字段，不覆盖用户已输入内容。
 * {@code referencePrice} 仅供参考，不写入实付费用。</p>
 *
 * @author howe
 */
@Data
@Schema(description = "待产包物品识别结果")
public class BagItemIdentifyVO {

    @Schema(description = "物品名称")
    private String name;

    @Schema(description = "分类（MOTHER/BABY）")
    private String category;

    @Schema(description = "数量")
    private String quantity;

    @Schema(description = "单位")
    private String unit;

    @Schema(description = "用途说明")
    private String purpose;

    @Schema(description = "品牌")
    private String brand;

    @Schema(description = "购买渠道")
    private String channel;

    @Schema(description = "参考价，仅供参考")
    private String referencePrice;

    @Schema(description = "商品链接")
    private String sourceUrl;

    @Schema(description = "商品图地址")
    private String sourceImageUrl;

    @Schema(description = "各字段来源说明：AI/链接/用户")
    private List<String> fieldSources;

    @Schema(description = "识别警告，例如部分字段无法确认")
    private List<String> warnings;
}
