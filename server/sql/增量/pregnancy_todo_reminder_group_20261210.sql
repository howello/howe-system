-- ============================================================
-- 孕期待办提醒组增量脚本
--
-- 已写入：pregnancy.sql 的「6、待办」一节（新库跑模块脚本即可，不需要本文件）
-- 适用：只给已建好、不打算重跑 pregnancy.sql 的库打补丁
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_todo_reminder_group_20261210.sql
-- 先于孕期服务升级执行。服务启动后的迁移任务还会再做一次按批归组，重跑安全。
-- 本增量执行结束可删除。
-- ============================================================

set @preg_todo_group_ddl = if(
  exists (
    select 1 from information_schema.columns
    where table_schema = database()
      and table_name = 'preg_todo'
      and column_name = 'reminder_group_id'
  ),
  'select 1',
  'alter table preg_todo
     add column reminder_group_id bigint unsigned default null comment ''提醒组ID（同一次创建的多时刻共享），用于合并推送频率与下次提醒'' after repeat_interval_days,
     add key idx_preg_todo_reminder_group (reminder_group_id, due_time)'
);
prepare preg_todo_group_stmt from @preg_todo_group_ddl;
execute preg_todo_group_stmt;
deallocate prepare preg_todo_group_stmt;
set @preg_todo_group_ddl = null;

-- 同一次保存的多个时刻：请求摘要相同且创建于同一秒，取最小 ID 作为组 ID。
update preg_todo t
join (
    select min(id) as group_id, request_hash, date_format(create_time, '%Y-%m-%d %H:%i:%s') as created_second
    from preg_todo
    where reminder_group_id is null and request_hash is not null and del_flag = '0'
    group by request_hash, date_format(create_time, '%Y-%m-%d %H:%i:%s')
) g on g.request_hash = t.request_hash
   and g.created_second = date_format(t.create_time, '%Y-%m-%d %H:%i:%s')
set t.reminder_group_id = g.group_id
where t.reminder_group_id is null and t.del_flag = '0';

-- 周期系列各期对齐到系列首条的提醒组。
update preg_todo t
join preg_todo h on h.id = t.series_id
set t.reminder_group_id = h.reminder_group_id
where t.series_id is not null
  and t.reminder_group_id is null
  and h.reminder_group_id is not null;

-- 其余未分组记录各自成组。
update preg_todo t
left join preg_todo h on h.id = t.series_id
set t.reminder_group_id = coalesce(h.reminder_group_id, t.series_id, t.id)
where t.reminder_group_id is null;
