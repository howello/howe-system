package com.howe.pregnancy.mapper;

import com.howe.pregnancy.domain.PregTodo;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * 待办数据层
 *
 * <p>周期系列以首条待办的主键作为 {@code series_id}，后续各期各行一条。
 * 后台按主键锁定系列首条时不套用列表可见条件，用户删除或隐藏记录后仍能停止系列。</p>
 *
 * @author howe
 */
public interface PregTodoMapper {

    /**
     * 按条件查询待办
     *
     * @param done 完成状态，可为空
     * @param from 起始日期，可为空
     * @param to   结束日期，可为空
     * @return 待办列表
     */
    List<PregTodo> selectList(@Param("done") Boolean done, @Param("from") LocalDate from,
                              @Param("to") LocalDate to);

    /**
     * 按主键查询（仅列表可见记录）
     *
     * @param id 待办 ID
     * @return 待办，不存在返回 null
     */
    PregTodo selectById(@Param("id") Long id);

    /**
     * 按主键查询（含隐藏记录）
     *
     * @param id 待办 ID
     * @return 待办，不存在返回 null
     */
    PregTodo selectAnyById(@Param("id") Long id);

    /**
     * 按主键加锁（含隐藏记录）
     *
     * @param id 待办 ID
     * @return 待办，不存在返回 null
     */
    PregTodo selectByIdForUpdate(@Param("id") Long id);

    /**
     * 锁定周期系列首条（含隐藏记录）
     *
     * @param id 首条待办 ID
     * @return 首条待办，不存在返回 null
     */
    PregTodo selectSeriesHeadForUpdate(@Param("id") Long id);

    /**
     * 按请求 ID 查询（含软删）
     *
     * @param requestId 请求 ID
     * @return 待办，不存在返回 null
     */
    PregTodo selectByRequest(@Param("requestId") String requestId);

    /**
     * 新增待办
     *
     * @param todo 待办
     * @return 影响行数
     */
    int insert(PregTodo todo);

    /**
     * 将周期首条的系列 ID 回填为自身主键
     *
     * @param id 首条待办 ID
     * @return 影响行数
     */
    int bindSeries(@Param("id") Long id);

    /** 锁定预约待办，含隐藏及用户删除的记录。 */
    PregTodo selectAppointmentTodoForUpdate(@Param("checkupId") Long checkupId);

    /** 按请求标识锁定系统提醒待办（含隐藏记录）。 */
    PregTodo selectByRequestForUpdate(@Param("requestId") String requestId);

    /** 为实际预约创建待办。 */
    int insertAppointmentTodo(@Param("checkupId") Long checkupId, @Param("title") String title,
                              @Param("date") LocalDate date, @Param("time") LocalTime time);

    /** 为预约产检创建前一天/当天的待办提醒。 */
    int insertSystemReminder(@Param("requestId") String requestId, @Param("title") String title,
                             @Param("date") LocalDate date, @Param("time") LocalTime time,
                             @Param("note") String note);

    /** 同步实际预约的标题和时刻，改期时重置完成状态。 */
    int updateAppointmentTodo(@Param("id") Long id, @Param("title") String title,
                              @Param("date") LocalDate date, @Param("time") LocalTime time,
                              @Param("resetDone") boolean resetDone);

    /** 同步预约产检的待办提醒内容与日期。 */
    int updateSystemReminder(@Param("id") Long id, @Param("title") String title,
                             @Param("date") LocalDate date, @Param("time") LocalTime time,
                             @Param("note") String note, @Param("resetDone") boolean resetDone);

    /** 预约结束或撤销时隐藏关联待办。 */
    int hideAppointmentTodo(@Param("checkupId") Long checkupId);

    /** 按请求标识隐藏已废弃的系统提醒待办。 */
    int hideByRequestId(@Param("requestId") String requestId);

    /**
     * 按版本更新
     *
     * @param todo 待办
     * @return 影响行数
     */
    int update(PregTodo todo);

    /**
     * 更新系列中尚未处理的后续条目
     *
     * @param id                  待办 ID
     * @param title               标题
     * @param note                备注
     * @param dueDate             日期
     * @param dueTime             时刻
     * @param repeatDaily         是否周期
     * @param repeatIntervalDays  间隔天数
     * @param updateBy            操作人
     * @return 影响行数
     */
    int updatePendingOccurrence(@Param("id") Long id, @Param("title") String title,
                                @Param("note") String note, @Param("dueDate") LocalDate dueDate,
                                @Param("dueTime") LocalTime dueTime, @Param("repeatDaily") Boolean repeatDaily,
                                @Param("repeatIntervalDays") Integer repeatIntervalDays,
                                @Param("version") Integer version,
                                @Param("updateBy") String updateBy);

    /**
     * 更新指定条目的内容与规则（不限是否已处理，由调用方决定范围）
     *
     * @param id                  待办 ID
     * @param title               标题
     * @param note                备注
     * @param dueDate             日期
     * @param dueTime             时刻
     * @param repeatDaily         是否周期
     * @param repeatIntervalDays  间隔天数
     * @param version             预期版本
     * @param updateBy            操作人
     * @return 影响行数
     */
    int updateOccurrence(@Param("id") Long id, @Param("title") String title,
                         @Param("note") String note, @Param("dueDate") LocalDate dueDate,
                         @Param("dueTime") LocalTime dueTime, @Param("repeatDaily") Boolean repeatDaily,
                         @Param("repeatIntervalDays") Integer repeatIntervalDays,
                         @Param("version") Integer version,
                         @Param("updateBy") String updateBy);

    /**
     * 原地推进系列中尚未处理的条目到最新一期
     *
     * @param id           待办 ID
     * @param dueDate      新日期
     * @param occurrenceNo 新期号
     * @param version      预期版本
     * @return 影响行数
     */
    int movePendingOccurrence(@Param("id") Long id, @Param("dueDate") LocalDate dueDate,
                              @Param("occurrenceNo") Integer occurrenceNo,
                              @Param("version") Integer version);

    /**
     * 标记本条已处理到期（提前完成时调用，完成状态已由用户勾选写入）
     *
     * @param id          待办 ID
     * @param processedAt 处理时刻
     * @param version     预期版本
     * @return 影响行数
     */
    int markProcessed(@Param("id") Long id, @Param("processedAt") LocalDateTime processedAt,
                      @Param("version") Integer version);

    /**
     * 到点提醒后标记本条已处理并自动置为完成
     *
     * <p>与 {@link #markProcessed} 共用「只处理一次」的并发保护；
     * 完成状态由服务端写入，用户之后仍可手动取消勾选。</p>
     *
     * @param id          待办 ID
     * @param processedAt 处理时刻
     * @param version     预期版本
     * @return 影响行数
     */
    int markProcessedAndDone(@Param("id") Long id, @Param("processedAt") LocalDateTime processedAt,
                             @Param("version") Integer version);

    /**
     * 为系列插入下一期
     *
     * @param todo 待办（含系列、标题、备注、日期、时刻与规则）
     * @return 影响行数
     */
    int insertOccurrence(PregTodo todo);

    /**
     * 查询系列内指定期号
     *
     * @param seriesId     系列 ID
     * @param occurrenceNo 期号
     * @return 待办，不存在返回 null
     */
    PregTodo selectBySeriesOccurrence(@Param("seriesId") Long seriesId,
                                      @Param("occurrenceNo") Integer occurrenceNo);

    /**
     * 查询系列中尚未处理的那一条
     *
     * @param seriesId 系列 ID
     * @return 待办 ID，不存在返回 null
     */
    Long selectPendingIdBySeries(@Param("seriesId") Long seriesId);

    /**
     * 按期号顺序锁定系列从指定期号起的所有条目（含隐藏记录）
     *
     * @param seriesId     系列 ID
     * @param occurrenceNo 起始期号
     * @return 待办列表
     */
    List<PregTodo> selectSeriesFromForUpdate(@Param("seriesId") Long seriesId,
                                             @Param("occurrenceNo") Integer occurrenceNo);

    /**
     * 停止系列并递增首条版本；已停止的系列不再重复写入
     *
     * @param id        首条待办 ID
     * @param stoppedAt 停止时刻
     * @return 影响行数，0 表示系列此前已停止
     */
    int stopSeries(@Param("id") Long id, @Param("stoppedAt") LocalDateTime stoppedAt);

    /**
     * 隐藏系列中从指定期号起尚未完成的条目（已提醒但未勾选的也一并隐藏）
     *
     * @param seriesId     系列 ID
     * @param occurrenceNo 起始期号
     * @return 影响行数
     */
    int hideUnprocessedFrom(@Param("seriesId") Long seriesId,
                            @Param("occurrenceNo") Integer occurrenceNo);

    /**
     * 递增首条版本（编辑系列内容但首条自身不改时使用）
     *
     * @param id              首条待办 ID
     * @param expectedVersion 预期版本
     * @return 影响行数
     */
    int bumpSeriesHeadVersion(@Param("id") Long id, @Param("expectedVersion") Integer expectedVersion);

    /**
     * 逻辑删除未删除的待办
     *
     * <p>不比对版本：列表快照里的版本可能已被到点提醒推进，
     * 删除作为幂等终止操作只按未删除条件生效。</p>
     *
     * @param id       待办 ID
     * @param updateBy 操作人
     * @return 影响行数
     */
    int logicalDelete(@Param("id") Long id,
                      @Param("updateBy") String updateBy);

    /**
     * 查询某天的待办
     *
     * @param dueDate 日期
     * @return 待办列表
     */
    List<PregTodo> selectByDay(@Param("dueDate") LocalDate dueDate);

    /**
     * 按日统计可见待办总数与未完成数量
     *
     * <p>总数用于判断当天是否有待办记录（离线归档），未完成数用于决定日历是否显示待办圆点。</p>
     *
     * @param from 起始日期
     * @param to   结束日期
     * @return 每行含 dueDate、total 与 pendingTotal
     */
    List<Map<String, Object>> countByDay(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * 查询已到点且尚未处理的普通待办（不含产检关联）
     *
     * @param now   当前时刻
     * @param limit 数量
     * @return 待办 ID 列表
     */
    List<Long> selectDueTodoIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * 查询提醒组内仍有效的时刻（去重）
     *
     * <p>删除单个时刻的整个系列后，该系列的所有条目都不再计入，
     * 提醒文案里的「一天几次」随之减少。</p>
     *
     * @param groupId 提醒组 ID
     * @return 去重后的时刻列表
     */
    List<LocalTime> selectReminderGroupTimes(@Param("groupId") Long groupId);

    /**
     * 查询提醒组内当前时刻之后最早的一条待提醒记录
     *
     * @param groupId   提醒组 ID
     * @param afterDate 当前业务日期
     * @param afterTime 当前业务时刻
     * @return 下一条待提醒记录，没有返回 null
     */
    PregTodo selectNextGroupReminder(@Param("groupId") Long groupId,
                                     @Param("afterDate") LocalDate afterDate,
                                     @Param("afterTime") LocalTime afterTime);

    /**
     * 为同一次创建的多条待办绑定提醒组
     *
     * @param groupId 提醒组 ID（组内首条待办 ID）
     * @param ids     待办 ID 列表
     * @return 影响行数
     */
    int bindReminderGroup(@Param("groupId") Long groupId, @Param("ids") List<Long> ids);

    /**
     * 为周期系列中尚未绑定提醒组的条目补齐组 ID
     *
     * @param seriesId 系列 ID
     * @param groupId  提醒组 ID
     * @return 影响行数
     */
    int bindSeriesReminderGroup(@Param("seriesId") Long seriesId, @Param("groupId") Long groupId);

    /**
     * 按请求摘要回填旧批量待办的提醒组
     *
     * <p>同一次保存的多个时刻写入相同的请求摘要，取同摘要中最小的待办 ID 作为组 ID，
     * 使升级前创建的早晚提醒也能合并统计。</p>
     *
     * @return 影响行数
     */
    int backfillReminderGroupsByHash();

    /**
     * 把周期系列各期的提醒组对齐到系列首条
     *
     * @return 影响行数
     */
    int alignSeriesReminderGroup();

    /**
     * 剩余未分组的待办各自成组
     *
     * @return 影响行数
     */
    int fillUngroupedReminderGroup();

    /**
     * 查询尚未建立系列的旧周期待办
     *
     * @param limit 数量
     * @return 待办 ID 列表
     */
    List<Long> selectLegacyRepeatingIds(@Param("limit") int limit);

    /**
     * 为缺少时刻的普通一次性待办补默认时刻
     *
     * @param defaultTime 默认时刻
     * @return 影响行数
     */
    int fillMissingOneTimeTimes(@Param("defaultTime") LocalTime defaultTime);

}
