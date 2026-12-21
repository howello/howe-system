package com.howe.pregnancy.service.impl;

import com.alibaba.fastjson2.JSON;
import com.fasterxml.jackson.databind.JsonNode;
import com.howe.common.utils.SecurityUtils;
import com.howe.pregnancy.constant.PregnancyConstants;
import com.howe.pregnancy.domain.PregBag;
import com.howe.pregnancy.domain.PregBagItem;
import com.howe.pregnancy.domain.PregExpense;
import com.howe.pregnancy.domain.dto.BagItemSaveBody;
import com.howe.pregnancy.domain.dto.BagProduct;
import com.howe.pregnancy.domain.vo.BagItemVO;
import com.howe.pregnancy.domain.vo.BagVO;
import com.howe.pregnancy.mapper.PregBagMapper;
import com.howe.pregnancy.service.IPregBagService;
import com.howe.pregnancy.service.IPregExpenseService;
import com.howe.pregnancy.service.IPregFileService;
import com.howe.pregnancy.service.IPregTaskService;
import com.howe.pregnancy.util.PregnancyAccessGuard;
import com.howe.pregnancy.util.PregnancyConfig;
import com.howe.pregnancy.util.PregnancyException;
import com.howe.pregnancy.util.PregnancySeedProvider;
import com.howe.pregnancy.util.PregnancyTimeUtils;
import com.howe.pregnancy.util.RequestHashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 待产包服务实现
 *
 * <p>物品实付金额统一保存在费用明细中，随物品 PATCH 的 {@code expense} 字段原子维护：
 * 省略不改，{@code null} 清除，{@code 0.00} 保留零元明细；切换准备状态不影响金额。</p>
 *
 * @author howe
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PregBagServiceImpl implements IPregBagService {

    private final PregBagMapper bagMapper;

    private final PregnancyAccessGuard accessGuard;

    private final PregnancySeedProvider seedProvider;

    private final IPregExpenseService expenseService;

    private final IPregTaskService taskService;

    private final IPregFileService fileService;

    private final ApplicationEventPublisher events;

    @Override
    public List<BagVO> listBags() {
        accessGuard.requireReadable();
        ensureSeeded();
        List<BagVO> result = new ArrayList<>();
        for (PregBag bag : bagMapper.selectBags()) {
            result.add(toBagVO(bag, true));
        }
        return result;
    }

    @Override
    public List<BagItemVO> listItems(Long bagId, String category, Boolean prepared) {
        accessGuard.requireReadable();
        ensureSeeded();
        validateCategory(category);
        return bagMapper.selectItems(bagId, category, prepared).stream()
                .map(this::toItemVO).toList();
    }

    @Override
    public BagItemVO getItem(Long id) {
        accessGuard.requireReadable();
        PregBagItem item = requireItem(id);
        return toItemVO(item);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BagItemVO createItem(BagItemSaveBody body) {
        accessGuard.requireWritable();
        ensureSeeded();
        validateCategory(body.getCategory());
        Long bagId = parseOptionalId(body.getBagId());
        if (bagId == null) {
            throw PregnancyException.invalid("清单ID不能为空");
        }
        if (bagMapper.selectBagById(bagId) == null) {
            throw PregnancyException.notFound();
        }
        Long actor = accessGuard.currentUserId();
        String requestId = requireRequestId(body.getRequestId());
        LocalDate purchaseDate = parsePurchaseDate(body.getPurchaseDate());
        String hash = RequestHashUtils.hash(body.getCategory(), body.getName(), body.getQuantity(),
                body.getUnit(), body.getPurpose(), body.getBrand(), body.getChannel(),
                body.getPrepared(), body.getExpense() == null ? null : body.getExpense().getAmount());

        if (purchaseDate != null) {
            hash = RequestHashUtils.hash(hash, purchaseDate);
        }
        if (hasProductInfo(body)) {
            hash = RequestHashUtils.hash(hash, body.getSourceUrl(), body.getSourceImageUrl(),
                    body.getReferencePrice());
        }

        String productJson = body.getProduct() == null ? null : JSON.toJSONString(body.getProduct());
        if (productJson != null || body.getImageFileId() != null) {
            hash = RequestHashUtils.hash(hash, productJson, body.getImageFileId());
        }
        PregBagItem existing = bagMapper.selectItemByRequest(requestId);
        if (existing != null) {
            if (!hash.equals(existing.getRequestHash())) {
                throw PregnancyException.idempotencyConflict(requestId);
            }
            if ("2".equals(existing.getDelFlag())) {
                throw PregnancyException.requestConsumed(requestId);
            }
            return toItemVO(existing);
        }

        PregBagItem item = new PregBagItem();
        item.setBagId(bagId);
        item.setCategory(body.getCategory());
        item.setName(body.getName().trim());
        item.setQuantity(body.getQuantity());
        item.setUnit(body.getUnit());
        item.setPurpose(body.getPurpose());
        item.setBrand(body.getBrand());
        item.setChannel(body.getChannel());
        item.setPurchaseDate(purchaseDate);
        item.setSourceUrl(normalizeSourceUrl(body.getSourceUrl()));
        item.setSourceImageUrl(normalizeSourceUrl(body.getSourceImageUrl()));
        item.setReferencePrice(parseReferencePrice(body.getReferencePrice()));
        item.setProductJson(productJson);
        if (body.getImageFileId() != null && item.getSourceImageUrl() == null) {
            try {
                item.setImageFileId(Long.valueOf(body.getImageFileId()));
            } catch (NumberFormatException e) {
                throw PregnancyException.invalid("图片文件ID格式不正确");
            }
        }
        item.setPrepared(Boolean.TRUE.equals(body.getPrepared()));
        item.setSortOrder(nextSortOrder(bagId));
        item.setActorUserId(actor);
        item.setRequestId(requestId);
        item.setRequestHash(hash);
        item.setCreateBy(SecurityUtils.getUsername());
        bagMapper.insertItem(item);
        if (item.getImageFileId() != null) {
            fileService.bind(PregnancyConstants.FILE_OWNER_BAG_ITEM, item.getId(), List.of(item.getImageFileId()));
        }
        if (item.getSourceImageUrl() != null) {
            events.publishEvent(new BagProductImages.Copy(item.getId(), item.getSourceImageUrl()));
        }
        applyExpense(item, body.getExpense());
        return toItemVO(bagMapper.selectItemById(item.getId()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BagItemVO updateItem(Long id, com.howe.pregnancy.domain.dto.BagItemUpdateBody body) {
        accessGuard.requireWritable();
        PregBagItem item = requireItem(id);
        if (body.getVersion() == null) {
            throw PregnancyException.versionConflict();
        }
        if (body.getCategory() != null) {
            validateCategory(body.getCategory());
            item.setCategory(body.getCategory());
        }
        if (body.getName() != null) {
            if (body.getName().isBlank()) {
                throw PregnancyException.invalid("物品名称不能为空");
            }
            item.setName(body.getName().trim());
        }
        if (body.getQuantity() != null) {
            item.setQuantity(body.getQuantity());
        }
        if (body.getUnit() != null) {
            item.setUnit(body.getUnit());
        }
        if (body.getPurpose() != null) {
            item.setPurpose(body.getPurpose());
        }
        if (body.getBrand() != null) {
            item.setBrand(body.getBrand());
        }
        if (body.getChannel() != null) {
            item.setChannel(body.getChannel());
        }
        if (body.getPurchaseDate() != null) {
            item.setPurchaseDate(parsePurchaseDate(body.getPurchaseDate()));
        }
        if (body.getPrepared() != null) {
            item.setPrepared(body.getPrepared());
        }
        if (body.getSourceUrl() != null) {
            item.setSourceUrl(normalizeSourceUrl(body.getSourceUrl()));
        }
        if (body.getProduct() != null) {
            item.setProductJson(JSON.toJSONString(body.getProduct()));
        }
        if (body.getSourceImageUrl() != null) {
            item.setSourceImageChanged(true);
            item.setSourceImageUrl(normalizeSourceUrl(body.getSourceImageUrl()));
        }
        if (body.getReferencePrice() != null) {
            item.setReferencePrice(parseReferencePrice(body.getReferencePrice()));
        }
        item.setVersion(body.getVersion());
        item.setUpdateBy(SecurityUtils.getUsername());
        if (bagMapper.updateItem(item) == 0) {
            throw PregnancyException.versionConflict();
        }
        if (item.isSourceImageChanged() && item.getSourceImageUrl() != null) {
            events.publishEvent(new BagProductImages.Copy(id, item.getSourceImageUrl()));
        }
        applyExpense(item, body.getExpense());
        return toItemVO(bagMapper.selectItemById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteItem(Long id, Integer version) {
        accessGuard.requireWritable();
        if (version == null) {
            throw PregnancyException.versionConflict();
        }
        requireItem(id);
        if (bagMapper.logicalDeleteItem(id, version, SecurityUtils.getUsername()) == 0) {
            throw PregnancyException.versionConflict();
        }
        // 删除物品时软删其费用并取消未完成生成任务
        fileService.detachAll(PregnancyConstants.FILE_OWNER_BAG_ITEM, id);
        expenseService.deleteBySource(PregnancyConstants.EXPENSE_SOURCE_BAG_ITEM, id);
        taskService.cancelByBusiness(PregnancyConstants.TASK_ITEM_CONTENT, id);
    }

    @Override
    public Map<String, Object> summary(Long bagId, String category) {
        accessGuard.requireReadable();
        validateCategory(category);
        Map<String, Object> counts = bagMapper.summary(bagId, category);
        int total = counts == null || counts.get("total") == null
                ? 0 : ((Number) counts.get("total")).intValue();
        int preparedCount = counts == null || counts.get("preparedCount") == null
                ? 0 : ((Number) counts.get("preparedCount")).intValue();

        BigDecimal subtotal = BigDecimal.ZERO;
        List<Map<String, Object>> byCategory = new ArrayList<>();
        List<PregBagItem> items = bagMapper.selectItems(bagId, category, null);
        Map<String, BigDecimal> categoryTotals = new LinkedHashMap<>();
        for (PregBagItem item : items) {
            PregExpense expense = null;
            var vo = expenseService.findBySlot(PregnancyConstants.EXPENSE_SOURCE_BAG_ITEM,
                    item.getId(), PregnancyConstants.EXPENSE_SLOT_TOTAL);
            if (vo != null) {
                expense = new PregExpense();
                expense.setAmount(vo.getAmount());
            }
            if (expense != null && expense.getAmount() != null) {
                subtotal = subtotal.add(expense.getAmount());
                categoryTotals.merge(item.getCategory(), expense.getAmount(), BigDecimal::add);
            }
        }
        categoryTotals.forEach((key, value) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("category", key);
            row.put("total", value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            byCategory.add(row);
        });

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("preparedCount", preparedCount);
        result.put("unpreparedCount", total - preparedCount);
        result.put("subtotal", subtotal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        result.put("byCategory", byCategory);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int ensureSeeded() {
        JsonNode seed = seedProvider.bag();
        if (seed == null || seed.isMissingNode() || seed.isNull()) {
            return 0;
        }
        String seedKey = seed.path("seedKey").asText(PregnancyConstants.DEFAULT_BAG_SEED);
        PregBag bag = bagMapper.selectBagBySeed(seedKey);
        if (bag == null) {
            bag = new PregBag();
            bag.setSeedKey(seedKey);
            bag.setName(seed.path("name").asText("待产包"));
            bag.setNote(seed.path("note").isTextual() ? seed.path("note").asText() : null);
            bag.setSortOrder(0);
            bagMapper.insertBag(bag);
            bag = bagMapper.selectBagById(bag.getId());
        }
        JsonNode items = seed.path("items");
        if (items == null || !items.isArray() || items.isEmpty()) {
            return 0;
        }
        int created = 0;
        int order = bagMapper.selectItems(bag.getId(), null, null).size();
        for (JsonNode node : items) {
            String itemSeed = node.path("seedKey").asText(null);
            if (itemSeed == null || itemSeed.isBlank()) {
                continue;
            }
            // 已存在（含软删）稳定键跳过，不覆盖用户修改也不恢复软删项
            if (bagMapper.selectItemBySeed(bag.getId(), itemSeed) != null) {
                continue;
            }
            PregBagItem item = new PregBagItem();
            item.setBagId(bag.getId());
            item.setSeedKey(itemSeed);
            item.setCategory(node.path("category").asText(PregnancyConstants.BAG_CATEGORY_MOTHER));
            item.setName(node.path("name").asText("物品"));
            item.setQuantity(node.path("quantity").isTextual() ? node.path("quantity").asText() : null);
            item.setUnit(node.path("unit").isTextual() ? node.path("unit").asText() : null);
            item.setPurpose(node.path("purpose").isTextual() ? node.path("purpose").asText() : null);
            item.setSortOrder(order++);
            item.setPrepared(Boolean.FALSE);
            item.setActorUserId(null);
            item.setCreateBy("system");
            bagMapper.insertItem(item);
            created++;
        }
        return created;
    }

    /**
     * 维护物品实付金额
     *
     * @param item    物品
     * @param expense 金额字段，可为 null 表示省略
     */
    private void applyExpense(PregBagItem item, BagItemSaveBody.ExpenseField expense) {
        if (expense == null) {
            return;
        }
        if (expense.getAmount() == null) {
            // 显式清除
            expenseService.upsertTotal(PregnancyConstants.EXPENSE_SOURCE_BAG_ITEM, item.getId(),
                    expense.getCategory() == null ? "BABY_ITEM" : expense.getCategory(),
                    expense.getLabel(), null, null, null);
            return;
        }
        if (expense.getAmount().isBlank()) {
            throw PregnancyException.invalid("金额不能为空");
        }
        BigDecimal amount = new BigDecimal(expense.getAmount().trim());
        LocalDate spentDate = expense.getSpentDate() == null || expense.getSpentDate().isBlank()
                ? PregnancyTimeUtils.businessToday()
                : PregnancyTimeUtils.parseDate(expense.getSpentDate(), "支出日期");
        expenseService.upsertTotal(PregnancyConstants.EXPENSE_SOURCE_BAG_ITEM, item.getId(),
                expense.getCategory() == null ? "BABY_ITEM" : expense.getCategory(),
                expense.getLabel(), amount, spentDate, null);
    }

    /**
     * 读取可选的购买日期。
     *
     * @param value 日期或空字符串
     * @return 购买日期
     */
    private LocalDate parsePurchaseDate(String value) {
        LocalDate date = PregnancyTimeUtils.parseOptionalDate(value, "购买日期");
        if (PregnancyTimeUtils.isAfterBusinessToday(date)) {
            throw PregnancyException.invalid("购买日期不能晚于今天");
        }
        return date;
    }

    /**
     * 判断请求是否携带商品信息
     *
     * @param body 保存请求
     * @return 任一商品字段非空返回 true
     */
    private boolean hasProductInfo(BagItemSaveBody body) {
        return body.getSourceUrl() != null || body.getSourceImageUrl() != null
                || body.getReferencePrice() != null;
    }

    /**
     * 规范化并校验商品链接
     *
     * <p>只接受 https 绝对地址，拒绝脚本、data、file、intent 等协议和带凭据的地址；
     * 保存链接不发起网络请求，抓取由识别服务单独做严格校验。</p>
     *
     * @param value 链接或空字符串
     * @return 链接，空字符串返回 null
     */
    private String normalizeSourceUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            java.net.URI uri = java.net.URI.create(text);
            String scheme = uri.getScheme();
            if (scheme == null || !"https".equalsIgnoreCase(scheme)
                    || uri.getHost() == null || uri.getHost().isBlank()
                    || uri.getUserInfo() != null) {
                throw new IllegalArgumentException();
            }
            if (text.length() > 2048) {
                throw PregnancyException.invalid("商品链接长度不能超过2048");
            }
            return text;
        } catch (IllegalArgumentException e) {
            throw PregnancyException.invalid("商品链接必须是有效的 https 地址");
        }
    }

    /**
     * 解析参考价
     *
     * <p>参考价只用于展示，不写入实付费用；空字符串表示清空。</p>
     *
     * @param value 金额文本
     * @return 参考价，空字符串返回 null
     */
    private BigDecimal parseReferencePrice(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            BigDecimal amount = new BigDecimal(value.trim());
            if (amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2
                    || amount.compareTo(new BigDecimal("9999999999.99")) > 0) {
                throw PregnancyException.invalid("参考价格式不正确");
            }
            return amount.setScale(2, java.math.RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw PregnancyException.invalid("参考价格式不正确");
        }
    }

    /**
     * 计算下一个排序值
     *
     * @param bagId 清单 ID
     * @return 排序值
     */
    private int nextSortOrder(Long bagId) {
        List<PregBagItem> items = bagMapper.selectItems(bagId, null, null);
        int max = -1;
        for (PregBagItem item : items) {
            if (item.getSortOrder() != null && item.getSortOrder() > max) {
                max = item.getSortOrder();
            }
        }
        return max + 1;
    }

    /**
     * 校验分类
     *
     * @param category 分类
     */
    private void validateCategory(String category) {
        if (category == null || category.isBlank()) {
            return;
        }
        if (!PregnancyConstants.BAG_CATEGORY_MOTHER.equals(category)
                && !PregnancyConstants.BAG_CATEGORY_BABY.equals(category)) {
            throw PregnancyException.invalid("未知的物品分类：" + category);
        }
    }

    /**
     * 校验请求 ID
     *
     * @param requestId 请求 ID
     * @return 去空白后的请求 ID
     */
    private String requireRequestId(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw PregnancyException.invalid("请求ID不能为空");
        }
        return requestId.trim();
    }

    /**
     * 解析可选 ID
     *
     * @param text 文本
     * @return ID
     */
    private Long parseOptionalId(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(text.trim());
        } catch (NumberFormatException e) {
            throw PregnancyException.invalid("ID 格式不正确：" + text);
        }
    }

    /**
     * 要求物品存在
     *
     * @param id 物品 ID
     * @return 物品
     */
    private PregBagItem requireItem(Long id) {
        PregBagItem item = bagMapper.selectItemById(id);
        if (item == null) {
            throw PregnancyException.notFound();
        }
        return item;
    }

    /**
     * 转换清单展示对象
     *
     * @param bag       清单
     * @param withItems 是否携带物品
     * @return 展示对象
     */
    private BagVO toBagVO(PregBag bag, boolean withItems) {
        BagVO vo = new BagVO();
        vo.setId(String.valueOf(bag.getId()));
        vo.setName(bag.getName());
        vo.setNote(bag.getNote());
        vo.setSortOrder(bag.getSortOrder());
        vo.setDefaultBag(PregnancyConstants.DEFAULT_BAG_SEED.equals(bag.getSeedKey()));
        if (withItems) {
            vo.setItems(bagMapper.selectItems(bag.getId(), null, null).stream()
                    .map(this::toItemVO).toList());
        }
        return vo;
    }

    /**
     * 转换物品展示对象
     *
     * @param item 物品
     * @return 展示对象
     */
    private BagItemVO toItemVO(PregBagItem item) {
        BagItemVO vo = new BagItemVO();
        vo.setId(String.valueOf(item.getId()));
        vo.setBagId(String.valueOf(item.getBagId()));
        vo.setCategory(item.getCategory());
        vo.setName(item.getName());
        vo.setQuantity(item.getQuantity());
        vo.setUnit(item.getUnit());
        vo.setPurpose(item.getPurpose());
        vo.setBrand(item.getBrand());
        vo.setChannel(item.getChannel());
        vo.setPurchaseDate(PregnancyTimeUtils.formatDate(item.getPurchaseDate()));
        vo.setProduct(JSON.parseObject(item.getProductJson(), BagProduct.class));
        vo.setImageFileId(item.getImageFileId() == null ? null : item.getImageFileId().toString());
        vo.setSourceUrl(item.getSourceUrl());
        vo.setSourceImageUrl(item.getSourceImageUrl());
        vo.setReferencePrice(item.getReferencePrice() == null ? null
                : item.getReferencePrice().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        vo.setIntroduction(seedProvider.bagIntroduction(item.getCategory(), item.getName()));
        vo.setImageUrl(seedProvider.bagImage(item.getCategory(), item.getName()));
        vo.setSortOrder(item.getSortOrder());
        vo.setPrepared(item.getPrepared());
        vo.setVersion(item.getVersion());
        vo.setAiText(item.getAiText());
        if (item.getAiImageKey() != null && !item.getAiImageKey().isBlank()) {
            vo.setAiImageUrl(com.howe.common.utils.ConfigUtils.getString(
                    com.howe.common.constant.ConfigConstants.STORAGE_R2_PUBLIC_URL)
                    + "/" + item.getAiImageKey());
        }
        vo.setContentTaskId(item.getCurrentContentTaskId() == null
                ? null : String.valueOf(item.getCurrentContentTaskId()));
        vo.setContentState(taskService.contentState(item.getCurrentContentTaskId()));
        vo.setExpense(expenseService.findBySlot(PregnancyConstants.EXPENSE_SOURCE_BAG_ITEM,
                item.getId(), PregnancyConstants.EXPENSE_SLOT_TOTAL));
        return vo;
    }
}
