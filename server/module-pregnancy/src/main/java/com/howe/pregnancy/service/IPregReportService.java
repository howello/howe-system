package com.howe.pregnancy.service;

import com.github.pagehelper.PageInfo;
import com.howe.pregnancy.domain.dto.ReportSaveBody;
import com.howe.pregnancy.domain.vo.ReportVO;

import java.time.LocalDate;

/**
 * 孕期报告服务
 *
 * @author howe
 */
public interface IPregReportService {

    /**
     * 查询报告列表
     *
     * @param from      起始报告日，可为空
     * @param to        结束报告日，可为空
     * @param checkupId 产检 ID，可为空
     * @return 报告列表
     */
    PageInfo<ReportVO> listReports(LocalDate from, LocalDate to, Long checkupId);

    /**
     * 查询报告详情
     *
     * @param id 报告 ID
     * @return 报告详情
     */
    ReportVO getReport(Long id);

    /**
     * 新增报告
     *
     * @param body 请求
     * @return 新建报告
     */
    ReportVO createReport(ReportSaveBody body);

    /**
     * 编辑报告
     *
     * @param id   报告 ID
     * @param body 请求
     * @return 更新后的报告
     */
    ReportVO updateReport(Long id, com.howe.pregnancy.domain.dto.ReportUpdateBody body);

    /**
     * 逻辑删除报告
     *
     * @param id      报告 ID
     * @param version 版本
     */
    void deleteReport(Long id, Integer version);
}
