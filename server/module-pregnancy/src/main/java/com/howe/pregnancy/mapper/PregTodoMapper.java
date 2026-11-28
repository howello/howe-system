package com.howe.pregnancy.mapper;

import com.howe.pregnancy.domain.PregTodo;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * 待办数据层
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
     * 按主键查询
     *
     * @param id 待办 ID
     * @return 待办，不存在返回 null
     */
    PregTodo selectById(@Param("id") Long id);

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

    /** 锁定预约待办，含隐藏及用户删除的记录。 */
    PregTodo selectAppointmentTodoForUpdate(@Param("checkupId") Long checkupId);

    /** 为实际预约创建待办。 */
    int insertAppointmentTodo(@Param("checkupId") Long checkupId, @Param("title") String title,
                              @Param("date") LocalDate date, @Param("time") LocalTime time);

    /** 同步实际预约的标题和时刻，改期时重置完成状态。 */
    int updateAppointmentTodo(@Param("id") Long id, @Param("title") String title,
                              @Param("date") LocalDate date, @Param("time") LocalTime time,
                              @Param("resetDone") boolean resetDone);

    /** 预约结束或撤销时隐藏关联待办。 */
    int hideAppointmentTodo(@Param("checkupId") Long checkupId);

    /**
     * 按版本更新
     *
     * @param todo 待办
     * @return 影响行数
     */
    int update(PregTodo todo);

    /**
     * 逻辑删除
     *
     * @param id       待办 ID
     * @param version  版本
     * @param updateBy 操作人
     * @return 影响行数
     */
    int logicalDelete(@Param("id") Long id, @Param("version") Integer version,
                      @Param("updateBy") String updateBy);

    /**
     * 查询某天的待办
     *
     * @param dueDate 日期
     * @return 待办列表
     */
    List<PregTodo> selectByDay(@Param("dueDate") LocalDate dueDate);

    /**
     * 按日统计待办数量
     *
     * @param from 起始日期
     * @param to   结束日期
     * @return 每行含 dueDate 与 total
     */
    List<Map<String, Object>> countByDay(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
