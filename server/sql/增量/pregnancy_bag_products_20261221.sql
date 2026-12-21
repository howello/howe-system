-- 待产包智能添加，已写入 pregnancy.sql 的建表及参数初始化部分。本增量执行结束可删除。
-- 兼容尚未加入商品链接、主图与参考价的旧库，重复执行不会重置已配置的凭据。
set @ddl = if(exists(select 1 from information_schema.columns
                     where table_schema = database() and table_name = 'preg_bag_item' and column_name = 'source_url'),
              'select 1', 'alter table preg_bag_item add column source_url             varchar(2048)   default null            comment ''商品链接''');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @ddl = if(exists(select 1 from information_schema.columns
                     where table_schema = database() and table_name = 'preg_bag_item' and column_name = 'source_image_url'),
              'select 1', 'alter table preg_bag_item add column source_image_url       varchar(2048)   default null            comment ''商品图地址（公网 https）''');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @ddl = if(exists(select 1 from information_schema.columns
                     where table_schema = database() and table_name = 'preg_bag_item' and column_name = 'reference_price'),
              'select 1', 'alter table preg_bag_item add column reference_price        decimal(12,2)   default null            comment ''识别参考价，仅供参考''');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @ddl = if(exists(select 1 from information_schema.columns
                     where table_schema = database() and table_name = 'preg_bag_item' and column_name = 'product_json'),
              'select 1', 'alter table preg_bag_item add column product_json           json            default null            comment ''选定商品、规格与参考价来源''');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

set @ddl = if(exists(select 1 from information_schema.columns
                     where table_schema = database() and table_name = 'preg_bag_item' and column_name = 'image_file_id'),
              'select 1', 'alter table preg_bag_item add column image_file_id          bigint unsigned default null            comment ''保留的私有原图文件ID''');
prepare stmt from @ddl;
execute stmt;
deallocate prepare stmt;

insert into sys_config (config_name, config_key, config_value, config_type, param_type, create_by, create_time, remark, `sensitive`)
select '孕期-聚推客推广者 ID', 'pregnancy.bag.jutuikePubId', '', 'N', '孕期', 'admin', sysdate(),
       '待产包单件商品查询，留空停用该来源', 'Y'
from dual
where not exists (select 1 from sys_config where config_key = 'pregnancy.bag.jutuikePubId');

insert into sys_config (config_name, config_key, config_value, config_type, param_type, create_by, create_time, remark, `sensitive`)
select '孕期-源头淘 API Key', 'pregnancy.bag.yuantoutaoApiKey', '', 'N', '孕期', 'admin', sysdate(),
       '待产包单件商品查询，留空停用该来源', 'Y'
from dual
where not exists (select 1 from sys_config where config_key = 'pregnancy.bag.yuantoutaoApiKey');
