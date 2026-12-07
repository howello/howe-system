-- ============================================================
-- 孕期待办提醒周期增量脚本
--
-- 已写入：pregnancy.sql 的「6、待办」一节（新库跑模块脚本即可，不需要本文件）
-- 适用：只给已建好、不打算重跑 pregnancy.sql 的库打补丁
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_todo_repeat_interval_20261207.sql
-- 先于孕期服务升级执行，已有每日提醒保留 1 天周期。
-- 本增量执行结束可删除。
-- ============================================================

set @preg_todo_interval_ddl = if(
  exists (
    select 1
    from information_schema.columns
    where table_schema = database()
      and table_name = 'preg_todo'
      and column_name = 'repeat_interval_days'
  ),
  'select 1',
  'alter table preg_todo add column repeat_interval_days tinyint unsigned not null default 1 comment ''企微提醒间隔天数'' after repeat_daily'
);
prepare preg_todo_interval_stmt from @preg_todo_interval_ddl;
execute preg_todo_interval_stmt;
deallocate prepare preg_todo_interval_stmt;
set @preg_todo_interval_ddl = null;
