package com.howe.pregnancy.service;

import com.howe.pregnancy.domain.dto.TodoBatchCreateBody;
import com.howe.pregnancy.domain.dto.TodoCreateBody;
import com.howe.pregnancy.domain.dto.TodoUpdateBody;
import com.howe.pregnancy.domain.vo.TodoVO;

import java.time.LocalDate;
import java.util.List;

/**
 * 待办服务
 *
 * <p>每个不同时刻都是一条独立待办，各自拥有独立的周期系列。
 * 周期续期由服务端按实际生成的条目推进，客户端不自行推算下一期。</p>
 *
 * @author howe
 */
public interface IPregTodoService {

    /**
     * 查询待办
     *
     * @param done 完成状态，可为空
     * @param from 起始日期，可为空
     * @param to   结束日期，可为空
     * @return 待办列表
     */
    List<TodoVO> list(Boolean done, LocalDate from, LocalDate to);

    /**
     * 新增单条待办（兼容旧客户端）
     *
     * @param body 请求
     * @return 新建待办
     */
    TodoVO create(TodoCreateBody body);

    /**
     * 批量新增待办，每个时刻建立独立系列
     *
     * @param body 请求
     * @return 生成的首批待办
     */
    List<TodoVO> createBatch(TodoBatchCreateBody body);

    /**
     * 编辑待办
     *
     * @param id   待办 ID
     * @param body 请求
     * @return 更新后的待办
     */
    TodoVO update(Long id, TodoUpdateBody body);

    /**
     * 删除待办；周期待办停止整个时刻的系列
     *
     * <p>删除是幂等的终止操作：重复删除或版本已被到点提醒推进时仍然成功。</p>
     *
     * @param id      待办 ID
     * @param version 版本（兼容旧客户端，不参与校验）
     */
    void delete(Long id, Integer version);

    /**
     * 查询某天的待办
     *
     * @param date 日期
     * @return 待办列表
     */
    List<TodoVO> listByDay(LocalDate date);

    /**
     * 处理一条到点待办：登记提醒并在启用时续下一期
     *
     * <p>定时扫描与提前完成共用本方法；锁首条、按期号锁定，行锁和期号唯一索引共同防止重复续期。
     * 企微开关不影响下一期生成。</p>
     *
     * @param id 待办 ID
     */
    void processDue(Long id);

    /**
     * 迁移旧周期待办：补系列 ID、按停机规则接续下一期，并补齐一次性待办默认时刻
     *
     * <p>重复执行不会重复建待办或重复发提醒。</p>
     */
    void migrateLegacy();
}
