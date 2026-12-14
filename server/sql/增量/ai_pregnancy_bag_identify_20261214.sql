-- ============================================================
-- 孕期-待产包物品识别 AI 场景路由（2026-12-14）
--
-- 已写入 ai.sql 的「6、业务场景路由种子」段；本文件只给已建好的库打补丁。
-- 执行：mysql -u root -p howe-system < 增量/ai_pregnancy_bag_identify_20261214.sql
--
-- 场景 pregnancy.bag.identify 分别建立 CHAT 与 VISION 两条路由；
-- 无可用模型时插入 0 行，接口会按「AI 未配置」降级并保留链接解析结果。
-- 不覆盖管理员已维护的同场景路由。
-- ============================================================

set @schema_name = database();

-- 文本识别
insert into ai_scene_route (scene, scene_name, capability, primary_model_id, params, enabled, remark, create_by, create_time)
select 'pregnancy.bag.identify', '待产包物品识别', 'CHAT', m.id,
       '{"temperature":0.2,"maxTokens":1200,"timeoutMs":18000}', 1,
       '待产包添加物品-文本与链接识别', 'admin', sysdate()
from ai_model m
where m.capability = 'CHAT' and m.enabled = 1
  and not exists (select 1 from ai_scene_route r
    where r.scene = 'pregnancy.bag.identify' and r.capability = 'CHAT')
order by (m.model_name = 'deepseek-flash') desc, m.id asc
limit 1;

-- 图片识别
insert into ai_scene_route (scene, scene_name, capability, primary_model_id, params, enabled, remark, create_by, create_time)
select 'pregnancy.bag.identify', '待产包物品识别', 'VISION', m.id,
       '{"temperature":0.2,"maxTokens":1200,"timeoutMs":20000}', 1,
       '待产包添加物品-图片识别', 'admin', sysdate()
from ai_model m
where m.capability = 'VISION' and m.enabled = 1
  and not exists (select 1 from ai_scene_route r
    where r.scene = 'pregnancy.bag.identify' and r.capability = 'VISION')
order by (m.model_name = 'deepseek-flash') desc, m.id asc
limit 1;

-- 商品页解析域名参数（留空时只保存链接，不主动抓取）
insert into sys_config (config_name, config_key, config_value, config_type, param_type, create_by, create_time, remark)
select '孕期-商品页解析域名', 'pregnancy.bag.productHosts', '', 'N', '孕期', 'admin', sysdate(),
       '允许自动解析的商品页面域名，逗号分隔；留空只保存链接不抓取'
from dual
where not exists (select 1 from sys_config where config_key = 'pregnancy.bag.productHosts');
