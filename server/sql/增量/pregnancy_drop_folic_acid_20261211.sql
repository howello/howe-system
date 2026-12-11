-- ============================================================
-- 移除「每日吃叶酸提醒」增量脚本
--
-- 已写入：pregnancy.sql 的「7、提醒规则」一节（新库跑模块脚本即可，不需要本文件）
-- 适用：只给已建好、不打算重跑 pregnancy.sql 的库打补丁
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_drop_folic_acid_20261211.sql
-- 先于孕期服务升级执行：服务端枚举已删除 FOLIC_ACID，残留规则行不会再被排程。
-- 本增量执行结束可删除。
-- ============================================================

-- 规则行逻辑删除（保留历史，不物理删除）。
update preg_reminder_rule
set del_flag = '2', update_time = now(3)
where rule_code = 'FOLIC_ACID' and del_flag = '0';

-- 取消尚未发送的叶酸提醒任务，避免升级后仍收到最后一条推送。
update preg_task
set status = 'CANCELLED', lease_token = null, lease_until = null, update_time = now(3)
where kind = 'RULE_REMINDER'
  and del_flag = '0'
  and dedup_key like 'RULE_REMINDER:FOLIC_ACID:%'
  and status in ('PENDING', 'RETRY_WAIT');
