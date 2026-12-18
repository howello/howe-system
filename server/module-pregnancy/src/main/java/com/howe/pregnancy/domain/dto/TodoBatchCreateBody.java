package com.howe.pregnancy.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 待办批量新增请求
 *
 * <p>一次保存多个时刻：每个时刻生成一条独立待办，各自建立提醒与续期系列。
 * 普通一次性任务至少有一个时刻，首个默认 08:00 由前端预填。</p>
 *
 * @author howe
 */
@Data
@Schema(description = "待办批量新增请求")
public class TodoBatchCreateBody {

    @Schema(description = "客户端请求ID")
    @Size(max = 64, message = "请求ID长度不能超过64")
    private String requestId;

    @Schema(description = "标题")
    @NotBlank(message = "待办标题不能为空")
    @Size(max = 200, message = "标题长度不能超过200")
    private String title;

    @Schema(description = "日期（一次性为发生日期，周期为开始日期，允许未来）")
    @NotBlank(message = "待办日期不能为空")
    private String dueDate;

    @Schema(description = "时刻列表（HH:mm），每个时刻生成一条独立待办")
    @NotEmpty(message = "请至少选择一个时刻")
    private List<String> dueTimes;

    @Schema(description = "是否为周期性任务")
    private Boolean repeatDaily;

    /** 提醒间隔天数，以开始日期为起点。 */
    private Integer repeatIntervalDays;

    @Schema(description = "周期结束日期（YYYY-MM-DD），含当天，空表示长期")
    private String repeatEndDate;

    @Schema(description = "备注")
    @Size(max = 2000, message = "备注长度不能超过2000")
    private String note;
}
