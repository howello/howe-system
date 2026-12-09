-- ============================================================
-- 孕期待办周期系列增量脚本
--
-- 已写入：pregnancy.sql 的「6、待办」一节（新库跑模块脚本即可，不需要本文件）
-- 适用：只给已建好、不打算重跑 pregnancy.sql 的库打补丁
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_todo_series_20261209.sql
-- 先于孕期服务升级执行。旧周期待办由服务迁移任务补齐系列 ID 与下一期。
-- 本增量执行结束可删除。
-- ============================================================

set @preg_todo_series_ddl = if(
  exists (
    select 1 from information_schema.columns
    where table_schema = database()
      and table_name = 'preg_todo'
      and column_name = 'series_id'
  ),
  'select 1',
  'alter table preg_todo
     add column series_id bigint unsigned default null comment ''周期系列ID（首条待办ID），一次性与产检待办为空'' after repeat_interval_days,
     add column occurrence_no int default null comment ''系列内期号，从1开始'' after series_id,
     add column processed_at datetime(3) default null comment ''本条已处理到期或提前完成的时刻，空表示待续期'' after occurrence_no,
     add column series_stopped_at datetime(3) default null comment ''系列停止时刻，仅首条填写'' after processed_at,
     add unique key uk_preg_todo_series_occurrence (series_id, occurrence_no),
     add key idx_preg_todo_pending (processed_at, due_date, due_time)'
);
prepare preg_todo_series_stmt from @preg_todo_series_ddl;
execute preg_todo_series_stmt;
deallocate prepare preg_todo_series_stmt;
set @preg_todo_series_ddl = null;

-- 旧周期待办直接成为系列首条；已删除的不恢复。
update preg_todo
set series_id = id, occurrence_no = 1
where repeat_daily = 1
  and series_id is null
  and del_flag = '0'
  and checkup_id is null
  and checkup_occurrence_date is null;

-- 普通一次性待办缺少时刻时补 08:00；已提醒或已完成的历史保持原样。
update preg_todo
set due_time = '08:00:00'
where repeat_daily = 0
  and due_time is null
  and done = 0
  and del_flag = '0'
  and checkup_id is null
  and checkup_occurrence_date is null;
