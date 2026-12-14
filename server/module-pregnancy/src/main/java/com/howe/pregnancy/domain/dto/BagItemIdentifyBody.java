package com.howe.pregnancy.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 待产包物品识别请求
 *
 * <p>文本、链接、图片至少提供一项；识别只生成可编辑草稿，不自动创建物品。
 * 图片须先通过 {@code /pregnancy/files} 上传为 TEMP 文件，再把文件 ID 传进来。</p>
 *
 * @author howe
 */
@Data
@Schema(description = "待产包物品识别请求")
public class BagItemIdentifyBody {

    @Schema(description = "分享文案或物品描述")
    @Size(max = 2000, message = "识别文字长度不能超过2000")
    private String text;

    @Schema(description = "商品链接，仅保存与受限解析")
    @Size(max = 2048, message = "商品链接长度不能超过2048")
    private String sourceUrl;

    @Schema(description = "已上传的 TEMP 图片文件 ID，字符串传递")
    @Size(max = 64, message = "文件ID长度不能超过64")
    private String imageFileId;

    @Schema(description = "分类提示（MOTHER/BABY）")
    private String categoryHint;
}
