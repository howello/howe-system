-- ============================================================
-- 孕期待办周期结束日期增量脚本
--
-- 已写入：pregnancy.sql 的「6、待办」一节（新库跑模块脚本即可，不需要本文件）
-- 适用：已有库在升级孕期服务前执行，原有周期待办保留长期提醒。
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_todo_repeat_end_date_20261218.sql
-- 本增量执行结束可删除。
-- ============================================================

set @preg_todo_end_ddl = if(
  exists (
    select 1 from information_schema.columns
    where table_schema = database()
      and table_name = 'preg_todo'
      and column_name = 'repeat_end_date'
  ),
  'select 1',
  'alter table preg_todo add column repeat_end_date date default null comment ''周期结束日期（含当天，空表示长期）'' after repeat_interval_days'
);
prepare preg_todo_end_stmt from @preg_todo_end_ddl;
execute preg_todo_end_stmt;
deallocate prepare preg_todo_end_stmt;
set @preg_todo_end_ddl = null;
