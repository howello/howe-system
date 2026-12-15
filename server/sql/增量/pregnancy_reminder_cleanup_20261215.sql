-- ============================================================
-- 孕期提醒规则精简与待办提醒迁移脚本
--
-- 已写入：pregnancy.sql 的「6、待办」「12、提醒规则」两节
-- 适用：只给已建好、不打算重跑 pregnancy.sql 的库打补丁
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_reminder_cleanup_20261215.sql
-- 先于孕期服务升级执行。脚本可重复执行。
-- 本增量执行结束可删除。
-- ============================================================

-- 1、删除已废弃的四条提醒规则（产检提前/当日、每日记录、待产包周提醒）。
update preg_reminder_rule
set del_flag = '2', update_time = now(3)
where rule_code in ('CHECKUP_BEFORE', 'CHECKUP_TODAY', 'DAILY_RECORD', 'BAG_WEEKLY')
  and del_flag = '0';

-- 2、取消不再发送的旧产检规则提醒任务（kind=REMINDER），改由待办提醒链路发送。
update preg_task
set status = 'CANCELLED', lease_token = null, lease_until = null, update_time = now(3)
where kind = 'REMINDER'
  and del_flag = '0'
  and status in ('PENDING', 'RETRY_WAIT');

-- 3、每日 18:10 记录提醒：复用普通周期待办，用户可编辑或删除停止。
insert into preg_todo (title, due_date, due_time, repeat_daily, repeat_interval_days, note, done,
    request_id, version, create_by, create_time)
select '每日记录提醒',
       case when curtime() >= '18:10:00' then date_add(curdate(), interval 1 day) else curdate() end,
       '18:10:00', 1, 1, '记录今天的孕期记录', 0, 'preg-daily-record-seed-v1', 1, 'system', now(3)
from dual
where not exists (select 1 from preg_todo where request_id = 'preg-daily-record-seed-v1');
update preg_todo
set series_id = id, occurrence_no = 1, reminder_group_id = id
where request_id = 'preg-daily-record-seed-v1' and series_id is null;

-- 4、为已预约产检补建前一天 20:00 与当天 07:30 的普通待办（与后端同步创建规则一致）。
insert into preg_todo (title, due_date, due_time, repeat_daily, repeat_interval_days,
    note, done, request_id, version, create_by, create_time)
select left(concat('产检提醒 · ', c.title, '（前一天）'), 200),
       date_sub(c.appointment_date, interval 1 day), '20:00:00', 0, 1,
       left(concat('明天 ', date_format(c.appointment_date, '%Y-%m-%d'),
           if(c.appointment_time is null, '', concat(' ', time_format(c.appointment_time, '%H:%i'))),
           if(c.hospital is null or c.hospital = '', '', concat(' · ', c.hospital)),
           if(c.location is null or c.location = '', '', concat(' · ', c.location))), 2000),
       0, concat('preg-checkup-reminder-', c.id, '-BEFORE'), 1, 'system', now(3)
from preg_checkup c
where c.del_flag = '0' and c.status = 'BOOKED' and c.appointment_date is not null
  and date_sub(c.appointment_date, interval 1 day) >= curdate()
  and not exists (
      select 1 from preg_todo t where t.request_id = concat('preg-checkup-reminder-', c.id, '-BEFORE')
  );

insert into preg_todo (title, due_date, due_time, repeat_daily, repeat_interval_days,
    note, done, request_id, version, create_by, create_time)
select left(concat('产检提醒 · ', c.title, '（当天）'), 200),
       c.appointment_date, '07:30:00', 0, 1,
       left(concat('今天 ', date_format(c.appointment_date, '%Y-%m-%d'),
           if(c.appointment_time is null, '', concat(' ', time_format(c.appointment_time, '%H:%i'))),
           if(c.hospital is null or c.hospital = '', '', concat(' · ', c.hospital)),
           if(c.location is null or c.location = '', '', concat(' · ', c.location))), 2000),
       0, concat('preg-checkup-reminder-', c.id, '-TODAY'), 1, 'system', now(3)
from preg_checkup c
where c.del_flag = '0' and c.status = 'BOOKED' and c.appointment_date is not null
  and c.appointment_date >= curdate()
  and not exists (
      select 1 from preg_todo t where t.request_id = concat('preg-checkup-reminder-', c.id, '-TODAY')
  );
