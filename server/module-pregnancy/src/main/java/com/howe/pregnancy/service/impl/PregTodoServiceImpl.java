package com.howe.pregnancy.service.impl;

import com.alibaba.fastjson2.JSONObject;
import com.howe.common.utils.SecurityUtils;
import com.howe.pregnancy.constant.PregnancyConstants;
import com.howe.pregnancy.domain.PregTask;
import com.howe.pregnancy.domain.PregTodo;
import com.howe.pregnancy.domain.dto.TodoBatchCreateBody;
import com.howe.pregnancy.domain.dto.TodoCreateBody;
import com.howe.pregnancy.domain.dto.TodoUpdateBody;
import com.howe.pregnancy.domain.vo.TodoVO;
import com.howe.pregnancy.mapper.PregTaskMapper;
import com.howe.pregnancy.mapper.PregTodoMapper;
import com.howe.pregnancy.service.IPregTodoService;
import com.howe.pregnancy.util.PregnancyAccessGuard;
import com.howe.pregnancy.util.PregnancyConfig;
import com.howe.pregnancy.util.PregnancyException;
import com.howe.pregnancy.util.PregnancyTimeUtils;
import com.howe.pregnancy.util.RequestHashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 待办服务实现
 *
 * <p>每个时刻一条实际待办，周期待办以首条 ID 作为系列 ID 逐期生成。
 * 到点续期与提前完成共用同一套「标记本期已处理 + 生成下一期」逻辑，
 * 企业微信关闭或发送失败都不影响下一期生成。</p>
 *
 * <p>系列中始终最多只有一条 {@code processed_at} 为空的待续期记录；
 * 停机错过多期时直接接到原日程的最新一期，中间漏掉的期次不补建、不补发。</p>
 *
 * @author howe
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PregTodoServiceImpl implements IPregTodoService {

    /** 同步任务单批处理上限 */
    private static final int MIGRATE_BATCH = 200;

    /** 每次保存允许的时刻数上限 */
    private static final int MAX_TIMES_PER_SAVE = 24;

    /** 本实例是否已完成一次旧数据迁移，避免定时任务反复全表扫描 */
    private final java.util.concurrent.atomic.AtomicBoolean migrated = new java.util.concurrent.atomic.AtomicBoolean();

    private final PregTodoMapper todoMapper;

    private final PregTaskMapper taskMapper;

    private final PregnancyAccessGuard accessGuard;

    @Override
    public List<TodoVO> list(Boolean done, LocalDate from, LocalDate to) {
        accessGuard.requireReadable();
        return todoMapper.selectList(done, from, to).stream().map(this::toVO).toList();
    }

    @Override
    public List<TodoVO> listByDay(LocalDate date) {
        return todoMapper.selectByDay(date).stream().map(this::toVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TodoVO create(TodoCreateBody body) {
        accessGuard.requireWritable();
        if ((body.getDueTime() == null || body.getDueTime().isBlank())
                && !Boolean.TRUE.equals(body.getRepeatDaily())) {
            // 普通一次性待办未选时刻时使用默认 08:00；周期任务必须明确选择时刻。
            body.setDueTime(PregnancyConstants.DEFAULT_TODO_TIME);
        }
        TodoBatchCreateBody batch = new TodoBatchCreateBody();
        batch.setRequestId(body.getRequestId());
        batch.setTitle(body.getTitle());
        batch.setDueDate(body.getDueDate());
        batch.setDueTimes(List.of(body.getDueTime() == null ? "" : body.getDueTime()));
        batch.setRepeatDaily(body.getRepeatDaily());
        batch.setRepeatIntervalDays(body.getRepeatIntervalDays());
        batch.setRepeatEndDate(body.getRepeatEndDate());
        batch.setNote(body.getNote());
        List<Long> ids = createBatchInternal(batch, false);
        return toVO(todoMapper.selectAnyById(ids.get(0)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<TodoVO> createBatch(TodoBatchCreateBody body) {
        accessGuard.requireWritable();
        return createBatchInternal(body, true).stream()
                .map(id -> toVO(todoMapper.selectAnyById(id)))
                .toList();
    }

    /**
     * 批量创建的内部实现
     *
     * <p>时刻去重并按时间排序；批量标识、请求号与排序序号计算 SHA-256 作为每行请求 ID，
     * 整批内容摘要写入 request_hash。重试时逐行核对摘要，相同则读回原记录，不同则返回冲突。</p>
     *
     * @param body       请求
     * @param batchStyle 是否使用批量幂等规则
     * @return 待办 ID 列表
     */
    private List<Long> createBatchInternal(TodoBatchCreateBody body, boolean batchStyle) {
        LocalDate dueDate = PregnancyTimeUtils.parseDate(body.getDueDate(), "待办日期");
        boolean repeat = Boolean.TRUE.equals(body.getRepeatDaily());
        LocalDate endDate = repeatEndDate(body.getRepeatEndDate(), repeat, dueDate, null);
        List<LocalTime> times = normalizeTimes(body.getDueTimes());
        if (!repeat && times.isEmpty()) {
            // 普通一次性待办未选时刻时可直接使用默认 08:00。
            times = List.of(LocalTime.parse(PregnancyConstants.DEFAULT_TODO_TIME));
        }
        requireTimes(times);
        int interval = intervalDays(body.getRepeatIntervalDays());
        String title = body.getTitle().trim();
        String requestId = body.getRequestId() == null ? null : body.getRequestId().trim();
        String digest = batchStyle
                ? RequestHashUtils.hash(title, dueDate, times, body.getNote(), repeat, interval)
                : legacyDigest(title, body.getDueDate(), times.get(0).toString(), body.getNote(), repeat, interval);
        // 长期任务沿用原摘要，旧客户端重试时仍能命中原记录。
        if (endDate != null) {
            digest = RequestHashUtils.hash(digest, endDate);
        }
        List<Long> ids = new ArrayList<>();
        if (requestId != null && !requestId.isEmpty()) {
            for (int index = 0; index < times.size(); index++) {
                PregTodo existing = todoMapper.selectByRequest(rowRequestId(requestId, index, batchStyle));
                if (existing == null) {
                    continue;
                }
                if (!digest.equals(existing.getRequestHash())) {
                    throw PregnancyException.idempotencyConflict(requestId);
                }
                if ("2".equals(existing.getDelFlag())) {
                    throw PregnancyException.requestConsumed(requestId);
                }
                ids.add(existing.getId());
            }
            if (!ids.isEmpty()) {
                if (ids.size() != times.size()) {
                    throw PregnancyException.idempotencyConflict(requestId);
                }
                return ids;
            }
        }
        for (int index = 0; index < times.size(); index++) {
            PregTodo todo = new PregTodo();
            todo.setTitle(title);
            todo.setDueDate(dueDate);
            todo.setDueTime(times.get(index));
            todo.setRepeatDaily(repeat);
            // 数据库中该列非空；一次性任务保留默认间隔但不参与续期。
            todo.setRepeatIntervalDays(interval);
            todo.setRepeatEndDate(endDate);
            todo.setNote(body.getNote());
            todo.setDone(Boolean.FALSE);
            todo.setRequestId(requestId == null || requestId.isEmpty() ? null
                    : rowRequestId(requestId, index, batchStyle));
            todo.setRequestHash(digest);
            todo.setCreateBy(SecurityUtils.getUsername());
            if (repeat) {
                todo.setOccurrenceNo(1);
            }
            todoMapper.insert(todo);
            if (repeat) {
                // 首条在同一事务内把系列 ID 回填为自身主键。
                todoMapper.bindSeries(todo.getId());
            }
            ids.add(todo.getId());
        }
        // 同一次保存的多个时刻共享提醒组 ID，推送文案据此合并「一天几次」与「下次提醒」。
        todoMapper.bindReminderGroup(ids.get(0), ids);
        return ids;
    }

    /** 旧版单条创建的请求摘要保持兼容。 */
    private String legacyDigest(String title, String dueDateText, String dueTimeText, String note,
                                boolean repeat, int interval) {
        String hash = repeat
                ? RequestHashUtils.hash(title, dueDateText, dueTimeText, note, true)
                : RequestHashUtils.hash(title, dueDateText, dueTimeText, note);
        return repeat && interval > 1 ? RequestHashUtils.hash(hash, interval) : hash;
    }

    /** 批量请求按去重时刻的排序序号派生每行请求 ID。 */
    private String rowRequestId(String requestId, int index, boolean batchStyle) {
        // 批量标识与排序序号计算 SHA-256，避免拼接后超出 request_id 的 64 字符上限。
        return batchStyle ? RequestHashUtils.hash("TODO_BATCH", requestId, index + 1) : requestId;
    }

    /** 时刻规范化：去空、去重并按时间排序。 */
    private List<LocalTime> normalizeTimes(List<String> raw) {
        Set<LocalTime> times = new LinkedHashSet<>();
        if (raw != null) {
            for (String text : raw) {
                LocalTime time = PregnancyTimeUtils.parseOptionalTime(text, "待办时刻");
                if (time != null) {
                    times.add(time);
                }
            }
        }
        if (times.size() > MAX_TIMES_PER_SAVE) {
            throw PregnancyException.invalid("单次最多选择 " + MAX_TIMES_PER_SAVE + " 个时刻");
        }
        List<LocalTime> result = new ArrayList<>(times);
        result.sort(Comparator.naturalOrder());
        return result;
    }

    /** 手动待办必须至少有一个时刻。 */
    private void requireTimes(List<LocalTime> times) {
        if (times.isEmpty()) {
            throw PregnancyException.invalid("请至少选择一个时刻");
        }
    }

    /** 周期结束日包含当天。编辑时未传沿用原值，显式空字符串恢复长期。 */
    private LocalDate repeatEndDate(String text, boolean repeat, LocalDate dueDate, LocalDate previous) {
        if (!repeat) {
            return null;
        }
        LocalDate endDate = text == null ? previous : PregnancyTimeUtils.parseOptionalDate(text, "结束日期");
        if (text != null && endDate != null && !PregnancyTimeUtils.formatDate(endDate).equals(text.trim())) {
            throw PregnancyException.invalid("结束日期无效");
        }
        if (endDate != null && endDate.isBefore(dueDate)) {
            throw PregnancyException.invalid("结束日期不能早于开始日期");
        }
        return endDate;
    }

    /** 旧客户端未传间隔时沿用每日提醒。 */
    private int intervalDays(Integer days) {
        if (days == null) return 1;
        if (days < 1 || days > 30) throw PregnancyException.invalid("提醒周期应在 1 至 30 天之间");
        return days;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TodoVO update(Long id, TodoUpdateBody body) {
        accessGuard.requireWritable();
        PregTodo snapshot = todoMapper.selectAnyById(id);
        if (snapshot == null || !"0".equals(snapshot.getDelFlag())) {
            throw PregnancyException.notFound();
        }
        PregTodo head = null;
        if (snapshot.getSeriesId() != null) {
            // 统一先锁首条，再锁所选条目，与定时续期保持相同加锁顺序。
            head = todoMapper.selectSeriesHeadForUpdate(snapshot.getSeriesId());
            if (head == null || head.getSeriesStoppedAt() != null) {
                throw PregnancyException.notFound();
            }
        }
        PregTodo current = todoMapper.selectByIdForUpdate(id);
        if (current == null || !"0".equals(current.getDelFlag())) {
            throw PregnancyException.notFound();
        }
        if (body.getVersion() == null || !body.getVersion().equals(current.getVersion())) {
            throw PregnancyException.versionConflict();
        }
        boolean repeat = Boolean.TRUE.equals(current.getRepeatDaily());
        if (body.getRepeatDaily() != null && Boolean.TRUE.equals(body.getRepeatDaily()) != repeat) {
            throw PregnancyException.invalid("待办类型创建后不可修改");
        }
        boolean doneOnly = body.getDone() != null && isContentUnchanged(body);
        if (doneOnly) {
            return toggleDone(current, head, body);
        }
        List<LocalTime> extraTimes = normalizeTimes(body.getExtraDueTimes());
        LocalDate dueDate = body.getDueDate() == null || body.getDueDate().isBlank()
                ? current.getDueDate() : PregnancyTimeUtils.parseDate(body.getDueDate(), "待办日期");
        LocalTime dueTime = body.getDueTime() == null
                ? current.getDueTime()
                : (body.getDueTime().isBlank() ? null : PregnancyTimeUtils.parseOptionalTime(body.getDueTime(), "待办时刻"));
        if (dueTime == null && current.getCheckupId() == null) {
            // 手动待办不允许以空时间保存；产检预约待办仍可按原规则留空时刻。
            dueTime = LocalTime.parse(PregnancyConstants.DEFAULT_TODO_TIME);
        }
        int interval = intervalDays(body.getRepeatIntervalDays() == null
                ? current.getRepeatIntervalDays() : body.getRepeatIntervalDays());
        LocalDate endDate = repeatEndDate(body.getRepeatEndDate(), repeat, dueDate, current.getRepeatEndDate());
        String title = body.getTitle() == null || body.getTitle().isBlank()
                ? current.getTitle() : body.getTitle().trim();
        String note = body.getNote() == null ? current.getNote() : body.getNote();

        if (!repeat) {
            current.setTitle(title);
            current.setDueDate(dueDate);
            current.setDueTime(dueTime);
            current.setRepeatIntervalDays(interval);
            current.setNote(note);
            current.setVersion(body.getVersion());
            current.setUpdateBy(SecurityUtils.getUsername());
            if (todoMapper.update(current) == 0) {
                throw PregnancyException.versionConflict();
            }
            createExtra(current, extraTimes, ensureReminderGroup(current));
            return toVO(todoMapper.selectAnyById(id));
        }

        // 按所选条目的版本校验；修改从所选这条起对后续条目一起生效。
        List<PregTodo> rows = todoMapper.selectSeriesFromForUpdate(current.getSeriesId(),
                current.getOccurrenceNo());
        if (rows.isEmpty() || !Objects.equals(rows.get(0).getId(), current.getId())) {
            throw PregnancyException.versionConflict();
        }
        long shift = ChronoUnit.DAYS.between(current.getDueDate(), dueDate);
        boolean extending = current.getRepeatEndDate() != null
                && (endDate == null || endDate.isAfter(current.getRepeatEndDate()));
        PregTodo latest = null;
        for (PregTodo row : rows) {
            if (!"0".equals(row.getDelFlag())) {
                continue;
            }
            latest = row;
            boolean selected = Objects.equals(row.getId(), current.getId());
            if (!selected && row.getProcessedAt() != null) {
                // 已提醒或已完成的历史记录保持原样。
                continue;
            }
            LocalDate targetDate = selected ? dueDate : row.getDueDate().plusDays(shift);
            LocalDate rowEnd = body.getRepeatEndDate() == null ? row.getRepeatEndDate() : endDate;
            if (rowEnd != null && targetDate.isAfter(rowEnd)) {
                // 从历史条目缩短周期时，下一期可能已经生成并进入待发队列。
                taskMapper.cancelByBusiness(PregnancyConstants.TASK_TODO_REMINDER, row.getId(),
                        PregnancyTimeUtils.now().toLocalDateTime());
                if (todoMapper.logicalDelete(row.getId(), SecurityUtils.getUsername()) == 0) {
                    throw PregnancyException.versionConflict();
                }
                continue;
            }
            row.setTitle(title);
            row.setNote(note);
            row.setDueDate(targetDate);
            row.setDueTime(dueTime);
            row.setRepeatIntervalDays(interval);
            row.setRepeatEndDate(rowEnd);
            row.setUpdateBy(SecurityUtils.getUsername());
            if (todoMapper.updateOccurrence(row) == 0) {
                throw PregnancyException.versionConflict();
            }
            syncRowReminder(todoMapper.selectAnyById(row.getId()));
        }
        // 周期规则变更额外递增首条版本；操作对象恰好是首条时已由上方更新递增，只算一次。
        if (!Objects.equals(head.getId(), current.getId())
                && todoMapper.bumpSeriesHeadVersion(head.getId(), head.getVersion()) == 0) {
            throw PregnancyException.versionConflict();
        }
        PregTodo edited = rows.get(0);
        createExtra(edited, extraTimes, ensureReminderGroup(edited));
        if (extending && latest != null && latest.getProcessedAt() != null) {
            // 自然到期后延长，从最后一次已处理的日期续排，不重发历史提醒或复用已撤销的期号。
            scheduleNext(head, edited, latest.getDueDate(), rows.get(rows.size() - 1).getOccurrenceNo());
        }
        return toVO(todoMapper.selectAnyById(id));
    }

    /** 内容字段是否都没有变化（只切换完成状态）。 */
    private boolean isContentUnchanged(TodoUpdateBody body) {
        return (body.getTitle() == null || body.getTitle().isBlank())
                && (body.getDueDate() == null || body.getDueDate().isBlank())
                && body.getDueTime() == null
                && body.getRepeatDaily() == null
                && body.getRepeatIntervalDays() == null
                && body.getRepeatEndDate() == null
                && body.getNote() == null
                && (body.getExtraDueTimes() == null || body.getExtraDueTimes().isEmpty());
    }

    /** 编辑时另加的时刻各自建立独立待办，周期任务同样只生成开始日期首条。 */
    private void createExtra(PregTodo source, List<LocalTime> extraTimes, Long reminderGroupId) {
        if (extraTimes == null || extraTimes.isEmpty()) {
            return;
        }
        boolean repeat = Boolean.TRUE.equals(source.getRepeatDaily());
        for (LocalTime time : extraTimes) {
            if (Objects.equals(source.getDueTime(), time)) {
                continue;
            }
            PregTodo extra = new PregTodo();
            extra.setTitle(source.getTitle());
            extra.setDueDate(source.getDueDate());
            extra.setDueTime(time);
            extra.setRepeatDaily(repeat);
            extra.setRepeatIntervalDays(source.getRepeatIntervalDays());
            extra.setRepeatEndDate(source.getRepeatEndDate());
            // 新增时刻与当前条目属于同一次设置，共享提醒组。
            extra.setReminderGroupId(reminderGroupId);
            extra.setNote(source.getNote());
            extra.setDone(Boolean.FALSE);
            extra.setCreateBy(SecurityUtils.getUsername());
            if (repeat) {
                extra.setOccurrenceNo(1);
            }
            todoMapper.insert(extra);
            if (repeat) {
                todoMapper.bindSeries(extra.getId());
            }
        }
    }

    /**
     * 确保待办拥有提醒组 ID
     *
     * <p>新建时组 ID 就是同批首条待办主键；升级前的旧待办首次编辑时，
     * 周期任务按系列首条补齐，一次性任务以自身成组。</p>
     *
     * @param current 当前待办
     * @return 提醒组 ID
     */
    private Long ensureReminderGroup(PregTodo current) {
        if (current.getReminderGroupId() != null) {
            return current.getReminderGroupId();
        }
        if (current.getSeriesId() != null) {
            // 优先沿用系列首条已有的组，保证同一批创建的多个时刻仍算一组。
            PregTodo head = todoMapper.selectAnyById(current.getSeriesId());
            Long groupId = head != null && head.getReminderGroupId() != null
                    ? head.getReminderGroupId() : current.getSeriesId();
            todoMapper.bindSeriesReminderGroup(current.getSeriesId(), groupId);
            return groupId;
        }
        todoMapper.bindReminderGroup(current.getId(), List.of(current.getId()));
        return current.getId();
    }

    /** 只切换完成状态；周期提前完成时立即生成下一期。 */
    private TodoVO toggleDone(PregTodo current, PregTodo head, TodoUpdateBody body) {
        boolean wasDone = Boolean.TRUE.equals(current.getDone());
        if (body.getDone() && !wasDone) {
            current.setDone(Boolean.TRUE);
            current.setDoneAt(PregnancyTimeUtils.now());
            current.setDoneBy(SecurityUtils.getUserId());
        } else if (!body.getDone() && wasDone) {
            current.setDone(Boolean.FALSE);
            current.setDoneAt(null);
            current.setDoneBy(null);
        }
        current.setVersion(body.getVersion());
        current.setUpdateBy(SecurityUtils.getUsername());
        if (todoMapper.update(current) == 0) {
            throw PregnancyException.versionConflict();
        }
        if (body.getDone() && !wasDone) {
            // 提前完成：本期待发提醒不再发送。
            taskMapper.cancelByBusiness(PregnancyConstants.TASK_TODO_REMINDER, current.getId(),
                    PregnancyTimeUtils.now().toLocalDateTime());
            if (head != null && current.getProcessedAt() == null) {
                PregTodo locked = todoMapper.selectByIdForUpdate(current.getId());
                if (locked != null && locked.getProcessedAt() == null) {
                    // 用户已提前勾选完成，续期时不再改写完成状态。
                    advanceSeries(head, locked, false);
                }
            }
        }
        return toVO(todoMapper.selectAnyById(current.getId()));
    }

    /**
     * 删除待办
     *
     * <p>周期待办停止整个时刻的系列。删除是幂等终止操作，
     * {@code version} 仅用于兼容旧客户端，不再参与校验。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Integer version) {
        accessGuard.requireWritable();
        PregTodo snapshot = todoMapper.selectAnyById(id);
        if (snapshot == null) {
            throw PregnancyException.notFound();
        }
        if (!"0".equals(snapshot.getDelFlag())) {
            // 已删除的记录重复删除按幂等处理，避免界面残留数据再次操作时报「资源不存在」。
            return;
        }
        if (snapshot.getSeriesId() != null) {
            // 统一先锁首条再锁所选条目，随后同事务停止系列。
            stopSeries(id);
            return;
        }
        PregTodo todo = todoMapper.selectByIdForUpdate(id);
        if (todo == null) {
            throw PregnancyException.notFound();
        }
        // 删除同样是幂等的终止操作：列表快照里的版本可能已被到点提醒推进，
        // 这里只按未删除条件逻辑删除，重复删除直接视为成功。
        if (todoMapper.logicalDelete(id, SecurityUtils.getUsername()) == 0) {
            PregTodo current = todoMapper.selectAnyById(id);
            if (current == null) {
                throw PregnancyException.notFound();
            }
            // 并发下另一请求已先删除：同样按成功处理。
            if (!"0".equals(current.getDelFlag())) {
                return;
            }
            throw PregnancyException.versionConflict();
        }
    }

    /**
     * 停止整个时刻的系列：取消待发提醒并隐藏未完成的后续记录
     *
     * <p>重复删除同一系列按幂等处理：已停止时不再报「资源不存在」，
     * 只补做取消待发提醒与隐藏残留条目。版本不再参与校验：列表快照里的版本
     * 可能已被到点续期推进；停止标记的写入由 {@code series_stopped_at is null}
     * 条件和行锁保证只成功一次。</p>
     *
     * @param id 所选待办 ID
     */
    private void stopSeries(Long id) {
        PregTodo snapshot = todoMapper.selectAnyById(id);
        if (snapshot == null || snapshot.getSeriesId() == null) {
            throw PregnancyException.notFound();
        }
        PregTodo head = todoMapper.selectSeriesHeadForUpdate(snapshot.getSeriesId());
        if (head == null) {
            throw PregnancyException.notFound();
        }
        PregTodo todo = todoMapper.selectByIdForUpdate(id);
        if (todo == null) {
            throw PregnancyException.notFound();
        }
        // 停止系列是幂等的终止操作：到点提醒或编辑会推进版本，删除不应因此失败。
        // 并发安全由「先锁首条、再锁条目」和 series_stopped_at is null 条件保证。
        if (head.getSeriesStoppedAt() == null
                && todoMapper.stopSeries(head.getId(), PregnancyTimeUtils.now().toLocalDateTime()) == 0) {
            throw PregnancyException.versionConflict();
        }
        int fromNo = todo.getOccurrenceNo() == null ? 1 : todo.getOccurrenceNo();
        List<PregTodo> rows = todoMapper.selectSeriesFromForUpdate(head.getId(), fromNo);
        for (PregTodo row : rows) {
            // 未完成条目（含已提醒但未勾选的）都不应再发出提醒。
            if (!Boolean.TRUE.equals(row.getDone())) {
                taskMapper.cancelByBusiness(PregnancyConstants.TASK_TODO_REMINDER, row.getId(),
                        PregnancyTimeUtils.now().toLocalDateTime());
            }
        }
        todoMapper.hideUnprocessedFrom(head.getId(), fromNo);
    }

    /**
     * 到点处理一条普通待办
     *
     * <p>非产检待办到点后自动置为完成，企微开关与发送结果都不影响这一状态；
     * 周期待办同时按间隔生成下一期。产检关联条目不进入这条链路。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processDue(Long id) {
        PregTodo todo = todoMapper.selectAnyById(id);
        if (todo == null || !"0".equals(todo.getDelFlag())
                || todo.getCheckupId() != null || todo.getProcessedAt() != null) {
            return;
        }
        if (todo.getSeriesId() == null) {
            if (todo.getDueTime() == null) {
                return;
            }
            enqueueReminder(todo);
            // 一次性待办到点后自动完成：只登记已处理并写入完成状态，不续期。
            todoMapper.markProcessedAndDone(todo.getId(), PregnancyTimeUtils.now().toLocalDateTime(),
                    todo.getVersion());
            return;
        }
        PregTodo head = todoMapper.selectSeriesHeadForUpdate(todo.getSeriesId());
        if (head == null || head.getSeriesStoppedAt() != null) {
            return;
        }
        PregTodo locked = todoMapper.selectByIdForUpdate(id);
        if (locked == null || !"0".equals(locked.getDelFlag()) || locked.getProcessedAt() != null) {
            return;
        }
        enqueueReminder(locked);
        // 到点提醒：本期自动置为完成，同时生成下一期。
        advanceSeries(head, locked, true);
    }

    /**
     * 周期续期
     *
     * <p>标记本期已处理后，按当前计划日期加间隔生成下一期；停机错过多期时
     * 直接接到原日程最新一期。到点时原本就登记本次提醒，并在 {@code completeOnDue}
     * 为 true 时把本期一并置为完成；提前完成时完成状态已由用户勾选写入，不再覆盖。</p>
     *
     * @param head           系列首条
     * @param current        本期
     * @param completeOnDue  到点自动完成时为 true，提前完成时为 false
     */
    private void advanceSeries(PregTodo head, PregTodo current, boolean completeOnDue) {
        LocalDateTime processed = PregnancyTimeUtils.now().toLocalDateTime();
        int updated = completeOnDue
                ? todoMapper.markProcessedAndDone(current.getId(), processed, current.getVersion())
                : todoMapper.markProcessed(current.getId(), processed, current.getVersion());
        if (updated == 0) {
            return;
        }
        scheduleNext(head, current, current.getDueDate(), current.getOccurrenceNo());
    }

    /**
     * 按最新规则续排，停机跨期时只保留下一条仍在提醒窗口内的待办。
     *
     * @param head 系列首条
     * @param current 提供标题、时刻与周期规则的条目
     * @param baseDate 最近处理的计划日期
     * @param lastNo 已占用的最大期号，包含因缩短周期撤销的条目
     */
    private void scheduleNext(PregTodo head, PregTodo current, LocalDate baseDate, Integer lastNo) {
        int interval = intervalDays(current.getRepeatIntervalDays());
        LocalTime time = current.getDueTime() == null ? LocalTime.of(8, 0) : current.getDueTime();
        LocalDateTime cutoff = PregnancyTimeUtils.now().toLocalDateTime()
                .minusMinutes(PregnancyConfig.reminderLateMinutes());
        LocalDate nextDate = baseDate;
        int targetNo = lastNo == null ? 1 : lastNo;
        do {
            nextDate = nextDate.plusDays(interval);
            if (current.getRepeatEndDate() != null && nextDate.isAfter(current.getRepeatEndDate())) {
                return;
            }
            targetNo++;
        } while (!nextDate.atTime(time).isAfter(cutoff));
        // 下一期沿用本时刻的提醒组，早晚提醒仍能相互看到对方的计划；
        // 升级前未分组的旧系列先按系列首条补齐，后续各期一并带上组 ID。
        Long groupId = current.getReminderGroupId();
        if (groupId == null) {
            groupId = head.getId();
            todoMapper.bindSeriesReminderGroup(head.getId(), groupId);
        }
        // 系列中最多只有一条尚未处理的记录；若仍存在则原地推进到最新一期。
        Long pendingId = todoMapper.selectPendingIdBySeries(head.getId());
        if (pendingId != null && !Objects.equals(pendingId, current.getId())) {
            PregTodo pendingNext = todoMapper.selectByIdForUpdate(pendingId);
            if (pendingNext != null) {
                todoMapper.movePendingOccurrence(pendingNext.getId(), nextDate, current.getRepeatEndDate(), targetNo,
                        pendingNext.getVersion());
                enqueueReminder(todoMapper.selectAnyById(pendingNext.getId()));
            }
            return;
        }
        PregTodo next = new PregTodo();
        next.setTitle(current.getTitle());
        next.setNote(current.getNote());
        next.setDueDate(nextDate);
        next.setDueTime(time);
        next.setRepeatDaily(Boolean.TRUE);
        next.setRepeatIntervalDays(interval);
        next.setRepeatEndDate(current.getRepeatEndDate());
        next.setReminderGroupId(groupId);
        next.setSeriesId(head.getId());
        next.setOccurrenceNo(targetNo);
        todoMapper.insertOccurrence(next);
        // 下一期的提醒按未来计划时刻排程，由任务扫描到点发送。
        enqueueReminder(todoMapper.selectAnyById(next.getId()));
    }

    /**
     * 为待办登记企微提醒
     *
     * <p>企微开关与发送结果都不阻塞下一期。只有用户主动完成的待办不再入队；
     * 到点自动完成（{@code done_by} 为空）仍需登记本次提醒。</p>
     *
     * @param todo 待办
     */
    private void enqueueReminder(PregTodo todo) {
        if (todo == null || !"0".equals(todo.getDelFlag())
                || (Boolean.TRUE.equals(todo.getDone()) && todo.getDoneBy() != null)
                || todo.getDueDate() == null || todo.getDueTime() == null) {
            return;
        }
        String dedupKey = todoDedupKey(todo.getId(), todo.getDueDate());
        JSONObject payload = new JSONObject();
        payload.put("date", todo.getDueDate().toString());
        payload.put("time", todo.getDueTime().toString());
        OffsetDateTime executeAt = todo.getDueDate().atTime(todo.getDueTime())
                .atZone(PregnancyTimeUtils.businessZone()).toOffsetDateTime();
        // 同一条待办改期时沿用原待发任务，避免同一条记录出现两个未发送任务。
        PregTask pending = taskMapper.selectPendingByBusiness(PregnancyConstants.TASK_TODO_REMINDER, todo.getId());
        if (pending != null) {
            taskMapper.reschedulePending(pending.getId(), todo.getVersion(), payload.toJSONString(),
                    todo.getDueDate().atTime(todo.getDueTime()));
            return;
        }
        PregTask existing = taskMapper.selectByDedupKey(dedupKey);
        if (existing != null) {
            // 已发送、运行中或结果不明的发生标识保留发送保护。
            return;
        }
        PregTask task = new PregTask();
        task.setKind(PregnancyConstants.TASK_TODO_REMINDER);
        task.setBusinessId(todo.getId());
        task.setBusinessVersion(todo.getVersion());
        task.setDedupKey(dedupKey);
        task.setPayloadJson(payload.toJSONString());
        task.setStageJson("{}");
        task.setStatus(PregnancyConstants.TASK_PENDING);
        task.setAttempt(0);
        task.setMaxAttempts(PregnancyConfig.taskMaxAttempts());
        task.setNextRunAt(executeAt);
        taskMapper.insert(task);
    }

    /** 同步尚未提醒的那一期待发任务。 */
    private void syncRowReminder(PregTodo row) {
        if (row == null || row.getDueDate() == null || row.getDueTime() == null
                || row.getProcessedAt() != null) {
            return;
        }
        PregTask task = taskMapper.selectPendingByBusiness(PregnancyConstants.TASK_TODO_REMINDER, row.getId());
        if (task == null) {
            return;
        }
        JSONObject payload = new JSONObject();
        payload.put("date", row.getDueDate().toString());
        payload.put("time", row.getDueTime().toString());
        taskMapper.reschedulePending(task.getId(), row.getVersion(), payload.toJSONString(),
                row.getDueDate().atTime(row.getDueTime()));
    }

    /** 待办提醒去重键：每条实际待办使用一个投递去重键。 */
    private static String todoDedupKey(Long todoId, LocalDate date) {
        return "TODO_DAILY:" + todoId + ":" + date;
    }

    @Override
    @Scheduled(initialDelay = 15_000L, fixedDelay = 300_000L)
    @Transactional(rollbackFor = Exception.class)
    public void migrateLegacy() {
        if (migrated.get()) {
            return;
        }
        try {
            int filled = todoMapper.fillMissingOneTimeTimes(
                    LocalTime.parse(PregnancyConstants.DEFAULT_TODO_TIME));
            if (filled > 0) {
                log.info("孕期一次性待办补齐默认时刻：{} 条", filled);
            }
            backfillReminderGroups();
            List<Long> ids = todoMapper.selectLegacyRepeatingIds(MIGRATE_BATCH);
            for (Long id : ids) {
                try {
                    migrateOne(id);
                } catch (RuntimeException e) {
                    // 单条异常不影响其余记录，重跑时按系列与期号唯一索引继续。
                    log.warn("迁移孕期待办失败：todoId={}", id, e);
                }
            }
            migrated.set(true);
        } catch (RuntimeException e) {
            log.warn("孕期旧待办迁移失败", e);
        }
    }

    /**
     * 回填升级前待办的提醒组
     *
     * <p>同一批保存的多个时刻共享请求摘要且创建于同一秒，按此归组；
     * 周期系列对齐到首条，剩余条目各自成组。SQL 均只处理空值，重跑安全。</p>
     */
    private void backfillReminderGroups() {
        int grouped = todoMapper.backfillReminderGroupsByHash();
        int aligned = todoMapper.alignSeriesReminderGroup();
        int single = todoMapper.fillUngroupedReminderGroup();
        if (grouped > 0 || aligned > 0 || single > 0) {
            log.info("孕期待办提醒组回填：按批 {} 条、系列对齐 {} 条、单独成组 {} 条", grouped, aligned, single);
        }
    }

    /**
     * 单条旧周期待办：设为系列首条；已完成的历史条目按停机规则恢复下一期
     *
     * <p>由 {@link #migrateLegacy()} 在同一事务内调用；期号唯一索引保证重跑安全。</p>
     *
     * @param id 待办 ID
     */
    private void migrateOne(Long id) {
        PregTodo todo = todoMapper.selectByIdForUpdate(id);
        if (todo == null || todo.getSeriesId() != null) {
            return;
        }
        todoMapper.bindSeries(id);
        todo = todoMapper.selectAnyById(id);
        if (todo == null || todo.getDueTime() == null || !Boolean.TRUE.equals(todo.getDone())) {
            // 未完成的首条仍由到点扫描处理，不提前生成下一期。
            return;
        }
        OffsetDateTime processedAt = todo.getDoneAt() == null ? PregnancyTimeUtils.now() : todo.getDoneAt();
        if (todoMapper.markProcessed(todo.getId(), processedAt.toLocalDateTime(), todo.getVersion()) > 0) {
            scheduleNext(todo, todo, todo.getDueDate(), todo.getOccurrenceNo());
        }
    }

    /**
     * 转换展示对象
     *
     * @param todo 待办
     * @return 展示对象
     */
    private TodoVO toVO(PregTodo todo) {
        TodoVO vo = new TodoVO();
        vo.setId(String.valueOf(todo.getId()));
        vo.setTitle(todo.getTitle());
        vo.setDueDate(PregnancyTimeUtils.formatDate(todo.getDueDate()));
        vo.setDueTime(todo.getDueTime() == null ? null : todo.getDueTime().toString());
        vo.setRepeatIntervalDays(todo.getRepeatIntervalDays());
        vo.setRepeatEndDate(PregnancyTimeUtils.formatDate(todo.getRepeatEndDate()));
        vo.setRepeatDaily(todo.getRepeatDaily());
        vo.setSeriesId(todo.getSeriesId() == null ? null : String.valueOf(todo.getSeriesId()));
        vo.setOccurrenceNo(todo.getOccurrenceNo());
        vo.setNote(todo.getNote());
        vo.setDone(todo.getDone());
        vo.setDoneAt(PregnancyTimeUtils.formatOffset(todo.getDoneAt() == null ? null : todo.getDoneAt().toInstant()));
        vo.setDoneBy(todo.getDoneBy() == null ? null : String.valueOf(todo.getDoneBy()));
        vo.setVersion(todo.getVersion());
        return vo;
    }
}
