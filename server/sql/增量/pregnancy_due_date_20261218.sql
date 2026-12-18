-- ============================================================
-- 孕期预产期参数增量脚本
--
-- 已写入：pregnancy.sql 的「14、参数种子」一节（新库不需要本文件）
-- 适用：已有库，仅补齐缺失的预产期参数，保留已配置的日期。
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_due_date_20261218.sql
-- 本增量执行结束可删除。
-- ============================================================

insert into sys_config (config_name, config_key, config_value, config_type, param_type, create_by, create_time, remark, `sensitive`)
select '孕期-预产期', 'pregnancy.dueDate', '', 'N', '孕期', 'admin', sysdate(),
       '格式 YYYY-MM-DD。填写后优先使用此日期，留空则按末次月经第一天加 280 天推算。', 'N'
from dual
where not exists (select 1 from sys_config where config_key = 'pregnancy.dueDate');
