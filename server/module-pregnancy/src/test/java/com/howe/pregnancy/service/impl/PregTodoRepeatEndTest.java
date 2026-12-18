package com.howe.pregnancy.service.impl;

import cn.hutool.core.io.FileUtil;
import com.howe.common.core.domain.entity.SysUser;
import com.howe.common.core.domain.model.LoginUser;
import com.howe.pregnancy.constant.PregnancyConstants;
import com.howe.pregnancy.domain.dto.TodoBatchCreateBody;
import com.howe.pregnancy.domain.dto.TodoCreateBody;
import com.howe.pregnancy.domain.dto.TodoUpdateBody;
import com.howe.pregnancy.domain.vo.TodoVO;
import com.howe.pregnancy.mapper.PregTaskMapper;
import com.howe.pregnancy.mapper.PregTodoMapper;
import com.howe.pregnancy.util.PregnancyAccessGuard;
import com.howe.pregnancy.util.PregnancyException;
import com.howe.pregnancy.util.PregnancyTimeUtils;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.File;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 周期待办结束日期回归测试，使用独立内存库，不连接业务库或发送消息。 */
class PregTodoRepeatEndTest {

    private final LocalDate start = PregnancyTimeUtils.businessToday().plusDays(1);
    private SqlSession session;
    private PregTodoServiceImpl service;
    private PregTaskMapper tasks;

    /** 加载正式映射和两张业务表，去掉仅 MySQL 使用的表选项。 */
    @BeforeEach
    void setUp() throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:;MODE=MySQL"));
        factory.setMapperLocations(new ClassPathResource("mapper/pregnancy/PregTodoMapper.xml"),
                new ClassPathResource("mapper/pregnancy/PregTaskMapper.xml"));
        session = factory.getObject().openSession();
        String sql = FileUtil.readUtf8String(new File(System.getProperty("basedir", "."), "../sql/pregnancy.sql"));
        try (Statement statement = session.getConnection().createStatement()) {
            for (String table : List.of("preg_todo", "preg_task")) {
                int begin = sql.indexOf("create table " + table + " (");
                statement.execute(sql.substring(begin, sql.indexOf(") engine=", begin) + 1));
            }
        }
        tasks = session.getMapper(PregTaskMapper.class);
        PregnancyAccessGuard access = new PregnancyAccessGuard(null, null) {
            /** 测试只建待办和任务表，角色由测试身份提供。 */
            @Override
            public Set<String> currentRoles() {
                return Set.of(PregnancyConstants.ROLE_MANAGER);
            }
        };
        service = new PregTodoServiceImpl(session.getMapper(PregTodoMapper.class), tasks, access);
        SysUser user = new SysUser();
        user.setUserName("test");
        LoginUser login = new LoginUser(1L, null, user, Set.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login, null));
    }

    /** 每个用例结束后释放内存库和测试身份。 */
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        if (session != null) {
            session.close();
        }
    }

    /** 创建间隔两天的周期任务。 */
    private TodoVO create(LocalDate date, LocalDate end) {
        TodoCreateBody body = new TodoCreateBody();
        body.setTitle("活动一下");
        body.setRepeatDaily(true);
        body.setRepeatIntervalDays(2);
        body.setDueDate(date.toString());
        body.setDueTime("08:00");
        body.setRepeatEndDate(end == null ? null : end.toString());
        return service.create(body);
    }

    /** 批量创建的时刻共享结束日期，同一请求号修改结束日期会发生冲突。 */
    @Test
    void batchIncludesEndDateInRequestHash() {
        TodoBatchCreateBody batch = new TodoBatchCreateBody();
        batch.setRequestId("test-batch");
        batch.setTitle("喝一口水");
        batch.setDueDate(start.toString());
        batch.setDueTimes(List.of("08:00", "20:00"));
        batch.setRepeatDaily(true);
        batch.setRepeatEndDate(start.toString());
        List<TodoVO> rows = service.createBatch(batch);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(todo -> start.toString().equals(todo.getRepeatEndDate())));
        assertEquals(rows, service.createBatch(batch));
        batch.setRepeatEndDate(start.plusDays(1).toString());
        assertThrows(PregnancyException.class, () -> service.createBatch(batch));
    }

    /** 禁止结束日期早于开始日期；同日允许，到期仍自动完成并提醒。 */
    @Test
    void sameDayIsInclusive() {
        assertThrows(PregnancyException.class, () -> create(start, start.minusDays(1)));
        long id = Long.parseLong(create(start, start).getId());
        service.processDue(id);
        assertEquals(1, service.list(true, null, null).size());
        assertTrue(service.list(false, null, null).isEmpty());
        assertNotNull(tasks.selectPendingByBusiness(PregnancyConstants.TASK_TODO_REMINDER, id));
    }

    /** 到点续到结束当天，提前完成末期后不再生成下一条。 */
    @Test
    void lastOccurrenceCanBeCompletedEarly() {
        LocalDate end = start.plusDays(2);
        service.processDue(Long.valueOf(create(start, end).getId()));
        TodoVO last = service.list(false, null, null).get(0);
        assertEquals(end.toString(), last.getDueDate());
        assertEquals(end.toString(), last.getRepeatEndDate());
        assertEquals(end.toString(), service.listByDay(end).get(0).getRepeatEndDate());
        TodoUpdateBody done = new TodoUpdateBody();
        done.setVersion(last.getVersion());
        done.setDone(true);
        service.update(Long.valueOf(last.getId()), done);
        assertTrue(service.list(false, null, null).isEmpty());
        assertEquals(2, service.list(true, null, null).size());
    }

    /** 缩短原本长期的系列会取消超期排程，再改回长期时可以继续。 */
    @Test
    void shortenAndExtendProcessedSeries() {
        long id = Long.parseLong(create(start, null).getId());
        service.processDue(id);
        TodoVO first = service.list(true, null, null).get(0);
        TodoVO pending = service.list(false, null, null).get(0);
        long pendingId = Long.parseLong(pending.getId());
        assertNull(pending.getRepeatEndDate());
        assertNotNull(tasks.selectPendingByBusiness(PregnancyConstants.TASK_TODO_REMINDER, pendingId));
        TodoUpdateBody change = new TodoUpdateBody();
        change.setVersion(first.getVersion());
        change.setRepeatEndDate(start.toString());
        TodoVO shortened = service.update(id, change);
        assertTrue(service.list(false, null, null).isEmpty());
        assertNull(tasks.selectPendingByBusiness(PregnancyConstants.TASK_TODO_REMINDER, pendingId));
        change.setVersion(shortened.getVersion());
        change.setRepeatEndDate("");
        service.update(id, change);
        TodoVO next = service.list(false, null, null).get(0);
        assertNull(next.getRepeatEndDate());
        assertEquals(start.plusDays(2).toString(), next.getDueDate());
        assertNotEquals(pending.getId(), next.getId());
    }

    /** 编辑时省略结束日期保留期限，额外时刻也要沿用。 */
    @Test
    void extraTimesInheritEndDate() {
        TodoVO first = create(start, start.plusDays(7));
        TodoUpdateBody change = new TodoUpdateBody();
        change.setVersion(first.getVersion());
        change.setExtraDueTimes(List.of("20:00"));
        service.update(Long.valueOf(first.getId()), change);
        List<TodoVO> rows = service.list(false, null, null);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(row -> first.getRepeatEndDate().equals(row.getRepeatEndDate())));
    }

    /** 停机错过多期时不得跨过结束日期生成新任务。 */
    @Test
    void catchUpStopsAfterEnd() {
        service.processDue(Long.valueOf(create(start.minusDays(14), start.minusDays(7)).getId()));
        assertTrue(service.list(false, null, null).isEmpty());
    }

    /** 编辑待办时结束日不得早于开始日，合法期限应传递到下一期。 */
    @Test
    void editPendingBeforeCompletion() {
        TodoVO first = create(start, null);
        long id = Long.parseLong(first.getId());
        TodoUpdateBody change = new TodoUpdateBody();
        change.setVersion(first.getVersion());
        change.setRepeatEndDate(start.minusDays(1).toString());
        assertThrows(PregnancyException.class, () -> service.update(id, change));
        change.setRepeatEndDate(start.plusDays(3).toString());
        service.update(id, change);
        service.processDue(id);
        TodoVO next = service.list(false, null, null).get(0);
        assertEquals(change.getRepeatEndDate(), next.getRepeatEndDate());
        service.processDue(Long.valueOf(next.getId()));
        assertTrue(service.list(false, null, null).isEmpty());
    }
}
