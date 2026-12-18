package com.howe.pregnancy.domain;

import com.howe.common.core.domain.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;

/**
 * 待办 preg_todo
 *
 * <p>允许未来日期，也允许提前勾选完成；完成后仍参与日历展示。
 * 待办不算实际记录，不参与「当天是否已有记录」的判定。</p>
 *
 * @author howe
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "孕期待办")
public class PregTodo extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @Schema(description = "待办ID")
    private Long id;

    @Schema(description = "标题")
    private String title;

    @Schema(description = "日期")
    private LocalDate dueDate;

    @Schema(description = "可选时刻")
    private LocalTime dueTime;

    @Schema(description = "是否为周期性任务")
    private Boolean repeatDaily;

    /** 提醒间隔天数，以开始日期为起点。 */
    private Integer repeatIntervalDays;

    @Schema(description = "周期结束日期，含当天，空表示长期")
    private LocalDate repeatEndDate;

    /** 同一次创建的多时刻共享的提醒组 ID（组内首条待办 ID），用于合并早晚提醒文案。 */
    @Schema(description = "提醒组ID")
    private Long reminderGroupId;

    @Schema(description = "关联产检ID，仅产检预约待办填写")
    private Long checkupId;

    @Schema(description = "产检待办原定日期")
    private LocalDate checkupOccurrenceDate;

    @Schema(description = "备注")
    private String note;

    @Schema(description = "是否完成")
    private Boolean done;

    @Schema(description = "完成时刻")
    private OffsetDateTime doneAt;

    @Schema(description = "完成人账号ID")
    private Long doneBy;

    /** 周期系列 ID：首条待办的 ID，后续各期沿用；一次性与产检待办为空。 */
    @Schema(description = "周期系列ID")
    private Long seriesId;

    /** 系列内期号，从 1 开始；与 series_id 组成唯一索引。 */
    @Schema(description = "系列内期号")
    private Integer occurrenceNo;

    /** 本条已处理到期的时刻；为空表示尚未续期，是系列中唯一待处理条目的识别标记。 */
    @Schema(description = "本条处理时刻")
    private OffsetDateTime processedAt;

    /** 系列停止时刻，仅首条填写；列表隐藏后后台仍按主键读取。 */
    @Schema(description = "系列停止时刻")
    private OffsetDateTime seriesStoppedAt;

    @Schema(description = "客户端请求ID")
    private String requestId;

    @Schema(description = "请求内容摘要")
    private String requestHash;

    @Schema(description = "版本号")
    private Integer version;
    @Schema(description = "删除标记（0存在 2删除）")
    private String delFlag;

}
