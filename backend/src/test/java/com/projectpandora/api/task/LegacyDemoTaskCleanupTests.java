package com.projectpandora.api.task;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LegacyDemoTaskCleanupTests {
    private static final String TITLE = "项目执行 · 梳理本周交付清单";
    private static final String DETAIL = "演示任务：梳理本周交付清单。";

    @Test void previewAndExplicitApplyAffectOnlyVerifiedTemplatesAndPreserveHistory() throws Exception {
        try (var db = fixture()) {
            assertThat(LegacyDemoTaskCleanup.preview(db)).containsExactly(10L, 11L);
            assertThat(count(db, "dispatch_tasks where deleted_at is not null")).isZero();
            assertThat(count(db, "notifications where read_at is not null")).isZero();

            assertThatThrownBy(() -> LegacyDemoTaskCleanup.apply(db, List.of(10L, 12L), 1, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
            assertThat(count(db, "dispatch_tasks where deleted_at is not null")).isZero();

            var result = LegacyDemoTaskCleanup.apply(db, List.of(10L, 11L), 1, Instant.now());
            assertThat(result.archived()).containsExactly(10L, 11L);
            assertThat(result.alreadyArchived()).isEmpty();
            assertThat(count(db, "dispatch_tasks where deleted_at is not null and deleted_by=1 and version=1")).isEqualTo(2);
            assertThat(count(db, "dispatch_tasks")).isEqualTo(7);
            assertThat(count(db, "task_notes where task_id=10")).isEqualTo(1);
            assertThat(count(db, "task_events where task_id in (10,11) and event_type='deleted' and actor_id=1")).isEqualTo(2);
            assertThat(count(db, "task_events where task_id=10 and event_type='created'")).isEqualTo(1);
            assertThat(count(db, "task_reviews where task_id=10 and status='canceled' and decided_at is not null")).isEqualTo(1);
            assertThat(count(db, "task_reviews where task_id=10 and status='approved'")).isEqualTo(1);
            assertThat(count(db, "notifications where read_at is not null")).isEqualTo(2);
            assertThat(count(db, "notifications where id in (3,4,5) and read_at is null")).isEqualTo(3);
            assertThat(LegacyDemoTaskCleanup.preview(db)).isEmpty();

            var repeated = LegacyDemoTaskCleanup.apply(db, List.of(10L, 11L), 1, Instant.now());
            assertThat(repeated.archived()).isEmpty();
            assertThat(repeated.alreadyArchived()).containsExactly(10L, 11L);
            assertThat(count(db, "task_events")).isEqualTo(3);
        }
    }

    @Test void rollsBackIfHistoryCannotBeRecorded() throws Exception {
        try (var db = fixture()) {
            sql(db, "alter table task_events add constraint prohibit_cleanup check (event_type <> 'deleted')");
            assertThatThrownBy(() -> LegacyDemoTaskCleanup.apply(db, List.of(10L), 1, Instant.now()))
                .isInstanceOf(SQLException.class);
            assertThat(count(db, "dispatch_tasks where deleted_at is not null")).isZero();
            assertThat(count(db, "task_reviews where task_id=10 and status='pending'")).isEqualTo(1);
            assertThat(count(db, "notifications where read_at is not null")).isZero();
        }
    }

    private Connection fixture() throws Exception {
        var db = DriverManager.getConnection("jdbc:h2:mem:cleanup_"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
        sql(db, "create table users(id bigint primary key, role varchar(30), disabled boolean)");
        sql(db, "insert into users values(1,'FOUNDER',false),(2,'STAFF',false),(3,'STAFF',false)");
        sql(db, """
            create table dispatch_tasks(id bigint primary key, title varchar(128), detail text, created_by bigint, assignee_id bigint,
              deleted_at timestamp(6), deleted_by bigint, updated_at timestamp(6), version bigint default 0)
            """);
        sql(db, "create table task_assignees(task_id bigint, user_id bigint)");
        sql(db, """
            create table task_events(task_id bigint, event_type varchar(32), actor_id bigint, note text, created_at timestamp(6))
            """);
        sql(db, "create table task_notes(task_id bigint, content text)");
        sql(db, "create table task_reviews(task_id bigint, status varchar(16), decided_at timestamp(6))");
        sql(db, "create table notifications(id bigint primary key, task_id bigint, type varchar(40), read_at timestamp(6))");
        task(db, 10, TITLE, DETAIL, 2, 2);
        task(db, 11, "经营计划 · 准备中期验收材料", "演示任务：准备中期验收材料。", 1, 1);
        task(db, 12, TITLE, "实际工作", 2, 2);
        task(db, 13, "改过的任务 · 梳理本周交付清单", DETAIL, 2, 2);
        task(db, 14, TITLE, DETAIL, 2, 3);
        task(db, 15, TITLE, DETAIL, 2, 2);
        task(db, 16, TITLE, "之前的工作演示任务：实际工作", 2, 2);
        sql(db, "insert into task_assignees values(15,3)");
        sql(db, "insert into task_notes values(10,'private note')");
        sql(db, "insert into task_reviews values(10,'pending',null),(10,'approved',current_timestamp)");
        sql(db, "insert into task_events values(10,'created',2,'old history',current_timestamp)");
        sql(db, """
            insert into notifications values(1,10,'task_assigned',null),(2,11,'task-review',null),
              (3,12,'task_assigned',null),(4,10,'company-example',null),(5,null,'task_assigned',null)
            """);
        return db;
    }

    private void task(Connection db, long id, String title, String detail, long owner, long assignee) throws Exception {
        try (var insert = db.prepareStatement("insert into dispatch_tasks(id,title,detail,created_by,assignee_id) values(?,?,?,?,?)")) {
            insert.setLong(1, id); insert.setString(2, title); insert.setString(3, detail);
            insert.setLong(4, owner); insert.setLong(5, assignee); insert.executeUpdate();
        }
        sql(db, "insert into task_assignees values("+id+","+assignee+")");
    }

    private void sql(Connection db, String sql) throws Exception {
        try (var s = db.createStatement()) { s.executeUpdate(sql); }
    }

    private int count(Connection db, String tableAndFilter) throws Exception {
        try (var s = db.createStatement(); var rows = s.executeQuery("select count(*) from "+tableAndFilter)) {
            rows.next(); return rows.getInt(1);
        }
    }
}
