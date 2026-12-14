-- ============================================================
-- 孕期-待产包商品信息扩展（2026-12-14）
--
-- 已写入 pregnancy.sql 的「8、待产包」建表段；本文件只给已建好的库打补丁。
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_bag_product_20261214.sql
--
-- 新增：
--   source_url        商品链接（仅保存，不主动抓取）
--   source_image_url  识别时匹配到的商品图地址（公网 https，展示前仍会校验）
--   reference_price   识别得到的参考价，仅供展示，不写入实付费用
-- ============================================================

set @schema_name = database();

-- 商品链接
set @sql = (select if(
  (select count(*) from information_schema.columns
    where table_schema = @schema_name and table_name = 'preg_bag_item' and column_name = 'source_url') = 0,
  'alter table preg_bag_item add column source_url varchar(2048) default null comment ''商品链接'' after purchase_date',
  'select 1'));
prepare stmt from @sql;
execute stmt;
deallocate prepare stmt;

-- 商品图地址
set @sql = (select if(
  (select count(*) from information_schema.columns
    where table_schema = @schema_name and table_name = 'preg_bag_item' and column_name = 'source_image_url') = 0,
  'alter table preg_bag_item add column source_image_url varchar(2048) default null comment ''商品图地址（公网 https）'' after source_url',
  'select 1'));
prepare stmt from @sql;
execute stmt;
deallocate prepare stmt;

-- 参考价
set @sql = (select if(
  (select count(*) from information_schema.columns
    where table_schema = @schema_name and table_name = 'preg_bag_item' and column_name = 'reference_price') = 0,
  'alter table preg_bag_item add column reference_price decimal(12,2) default null comment ''识别参考价，仅供参考'' after source_image_url',
  'select 1'));
prepare stmt from @sql;
execute stmt;
deallocate prepare stmt;
