package com.howe.pregnancy.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 待办展示对象
 *
 * @author howe
 */
@Data
@Schema(description = "待办")
public class TodoVO {

    @Schema(description = "待办ID")
    private String id;

    @Schema(description = "标题")
    private String title;

    @Schema(description = "日期")
    private String dueDate;

    @Schema(description = "可选时刻")
    private String dueTime;

    @Schema(description = "是否每天重复提醒")
    private Boolean repeatDaily;

    /** 提醒间隔天数，以开始日期为起点。 */
    private Integer repeatIntervalDays;

    @Schema(description = "周期结束日期（YYYY-MM-DD），含当天，空表示长期")
    private String repeatEndDate;

    @Schema(description = "周期系列ID，一次性待办为空")
    private String seriesId;

    @Schema(description = "系列内期号，一次性待办为空")
    private Integer occurrenceNo;

    @Schema(description = "备注")
    private String note;

    @Schema(description = "是否完成")
    private Boolean done;

    @Schema(description = "完成时刻")
    private String doneAt;

    @Schema(description = "完成人账号ID")
    private String doneBy;

    @Schema(description = "版本号")
    private Integer version;
}
