-- ============================================================
-- 待产包识别、物品介绍与配图路由增量脚本
--
-- 已写入：ai.sql 的「6. 业务场景路由种子」一节。
-- 适用：已安装 AI 模块的已有库。不要在已有库重跑完整 ai.sql。
-- 执行：mysql -u root -p howe-system < 增量/pregnancy_bag_ai_routes_20261221.sql
-- 不修改全局 AI 开关。若服务已加载路由缓存，请在后台保存一次场景路由或重启后端。
-- 本增量执行结束可删除。
-- ============================================================

-- 待产包场景路由（可单独重跑）：仅补缺失的场景与能力，保留已有配置和自定义场景名称。
-- 新库录入并启用渠道与模型后，再单独执行本段。缺少对应能力时跳过，不写入无效模型 ID。
insert into ai_scene_route (scene, scene_name, capability, primary_model_id, params, enabled, remark, create_by, create_time)
select seed.scene, coalesce(max(r.scene_name), seed.scene_name), seed.capability,
       chosen.id, seed.route_params, 1, seed.remark, 'admin', current_timestamp
from (
    select 'pregnancy.bag.identify' as scene, '待产包物品识别' as scene_name, 'CHAT' as capability,
           '{"temperature":0.2,"maxTokens":1200,"timeoutMs":18000}' as route_params, '待产包添加物品-文本与链接识别' as remark
    union all
    select 'pregnancy.bag.identify', '待产包物品识别', 'VISION',
           '{"temperature":0.2,"maxTokens":1200,"timeoutMs":20000}', '待产包添加物品-图片识别'
    union all
    select 'pregnancy.bag.item', '待产包物品介绍与配图', 'CHAT',
           '{"temperature":0.3,"maxTokens":600}', '待产包详情-物品介绍'
    union all
    select 'pregnancy.bag.item', '待产包物品介绍与配图', 'IMAGE',
           '{"size":"1024*1024"}', '待产包详情-无商品主图和用户原图时生成示意图'
) seed
join (
    -- 对话沿用 deepseek-flash 优先规则，其余按渠道优先级、模型 ID 选取。
    select m.id, m.capability,
           row_number() over (
               partition by m.capability
               order by case when m.capability = 'CHAT' and m.model_name = 'deepseek-flash' then 0 else 1 end,
                        c.priority, m.id
           ) as model_rank
    from ai_model m
    join ai_channel c on c.id = m.channel_id and c.enabled = 1
    where m.enabled = 1 and m.capability in ('CHAT', 'VISION', 'IMAGE')
) chosen on chosen.capability = seed.capability and chosen.model_rank = 1
left join ai_scene_route r on r.scene = seed.scene
group by seed.scene, seed.scene_name, seed.capability, chosen.id, seed.route_params, seed.remark
having count(case when r.capability = seed.capability then 1 end) = 0;

-- 核对四项路由的主模型配置。已停用或需调整的路由请在「AI 管理 > AI 场景路由」中维护。
select expected.scene, expected.capability, r.primary_model_id, m.model_name,
       case
           when r.id is null then '未创建，请启用相应渠道与模型后重跑'
           when r.enabled = 0 then '路由已停用，保留原配置'
           when m.id is null or m.enabled = 0 or m.capability <> expected.capability then '请检查主模型配置'
           when c.id is null or c.enabled = 0 then '请检查主模型渠道'
           else '路由和主模型已启用'
       end as route_status
from (
    select 'pregnancy.bag.identify' as scene, 'CHAT' as capability
    union all select 'pregnancy.bag.identify', 'VISION'
    union all select 'pregnancy.bag.item', 'CHAT'
    union all select 'pregnancy.bag.item', 'IMAGE'
) expected
left join ai_scene_route r on r.scene = expected.scene and r.capability = expected.capability
left join ai_model m on m.id = r.primary_model_id
left join ai_channel c on c.id = m.channel_id
order by expected.scene, expected.capability;
