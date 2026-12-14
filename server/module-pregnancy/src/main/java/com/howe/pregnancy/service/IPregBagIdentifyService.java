package com.howe.pregnancy.service;

import com.howe.pregnancy.domain.dto.BagItemIdentifyBody;
import com.howe.pregnancy.domain.vo.BagItemIdentifyVO;

/**
 * 待产包物品识别服务
 *
 * <p>识别发生在物品创建之前：只生成一份可编辑草稿，不写物品、费用、
 * 准备状态，也不启动物品内容生成任务。</p>
 *
 * @author howe
 */
public interface IPregBagIdentifyService {

    /**
     * 识别待产包物品
     *
     * @param body 识别请求
     * @return 可编辑草稿；AI 不可用时返回链接解析结果与警告
     */
    BagItemIdentifyVO identify(BagItemIdentifyBody body);
}
