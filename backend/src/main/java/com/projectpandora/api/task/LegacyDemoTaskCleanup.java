package com.projectpandora.api.task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** Explicit operator command. Nothing invokes this during service startup. */
public final class LegacyDemoTaskCleanup {
    private static final String CONFIRM = "ARCHIVE-LEGACY-DEMO-TASKS";
    private static final String EVENT_NOTE = "一次性清理旧版演示任务";
    private static final Set<String> TITLE_PREFIXES = Set.of("经营计划", "部门交付", "团队协作", "项目执行");
    private static final Set<String> TITLE_TEMPLATES = Set.of(
        "梳理本周交付清单", "完成客户需求核对", "整理接口联调记录", "跟进质量问题修复",
        "提交阶段进展说明", "复核测试用例边界", "核对验收演示流程", "整理下周工作计划",
        "确认资料归档目录", "评审任务拆分方案", "补充历史工作记录", "准备中期验收材料"
    );
    private static final Set<String> TASK_NOTIFICATION_TYPES = Set.of(
        "task", "task-review", "task_assigned", "task_approval_pending", "task_approval_approved",
        "task_approval_rejected", "task_creation_expired", "task_withdrawn", "task_deleted",
        "done_approved", "done_rejected", "change_pending", "change_approved", "change_rejected",
        "delete_pending", "delete_approved", "delete_rejected"
    );
    private static final String MATCH_BASE = """
        select t.id,t.title,t.detail,t.deleted_at from dispatch_tasks t
        where t.created_by=t.assignee_id
        and exists (select 1 from task_assignees a where a.task_id=t.id and a.user_id=t.assignee_id)
        and not exists (select 1 from task_assignees a where a.task_id=t.id and a.user_id<>t.assignee_id)
        """;

    private LegacyDemoTaskCleanup() {}

    public static void main(String[] args) throws Exception {
        if (Arrays.equals(args, new String[]{"--help"})) {
            System.out.println("[--preview] | --apply " + CONFIRM + " <founder-id> <reviewed-id[,reviewed-id...]> <existing-backup-file>");
            return;
        }
        boolean preview = args.length == 0 || Arrays.equals(args, new String[]{"--preview"});
        if (!preview && (args.length != 5 || !args[0].equals("--apply") || !args[1].equals(CONFIRM)))
            throw new IllegalArgumentException("Invalid arguments; use --help");
        long actorId = preview ? 0 : Long.parseLong(args[2]);
        List<Long> reviewed = preview ? List.of() : Arrays.stream(args[3].split(",", -1)).map(Long::parseLong).toList();
        if (!preview) {
            var backup = Path.of(args[4]);
            if (!Files.isRegularFile(backup) || !Files.isReadable(backup) || Files.size(backup) == 0)
                throw new IllegalArgumentException("Apply requires an existing, readable, nonempty database backup file");
        }
        String url = databaseUrl(System.getenv("SPRING_DATASOURCE_URL"));
        String user = System.getenv("SPRING_DATASOURCE_USERNAME");
        String password = System.getenv("SPRING_DATASOURCE_PASSWORD");
        if (url.startsWith("jdbc:mysql:") && (user == null || password == null))
            throw new IllegalArgumentException("Set the application's SPRING_DATASOURCE_USERNAME and SPRING_DATASOURCE_PASSWORD");
        try (var c = DriverManager.getConnection(url, user == null ? "sa" : user, password == null ? "" : password)) {
            if (preview) {
                System.out.println("PREVIEW task IDs: " + preview(c));
                return;
            }
            System.out.println("APPLY reviewed task IDs: " + reviewed);
            var result = apply(c, reviewed, actorId, Instant.now());
            System.out.println("Archived: " + result.archived() + "; already archived: " + result.alreadyArchived());
            System.out.println("Canceled pending reviews: " + result.canceledReviews() + "; marked notifications read: " + result.readNotifications());
        }
    }

    private static String databaseUrl(String url) {
        if (url == null || !(url.startsWith("jdbc:h2:file:") || url.startsWith("jdbc:mysql:")))
            throw new IllegalArgumentException("Set SPRING_DATASOURCE_URL explicitly to an existing H2 file or MySQL database");
        if (url.toLowerCase(Locale.ROOT).matches(".*[?;&](?:user|password)\\s*=.*"))
            throw new IllegalArgumentException("Set JDBC credentials in the Spring datasource environment variables");
        if (url.startsWith("jdbc:h2:file:")) {
            String file = url.substring("jdbc:h2:file:".length()).split(";", 2)[0];
            if (!Path.of(file).isAbsolute())
                throw new IllegalArgumentException("The H2 database path must be absolute");
            if (url.toUpperCase(Locale.ROOT).contains(";IFEXISTS=FALSE"))
                throw new IllegalArgumentException("The H2 cleanup command cannot create a database");
            if (!url.toUpperCase(Locale.ROOT).contains(";IFEXISTS=TRUE")) url += ";IFEXISTS=TRUE";
        }
        return url;
    }

    static List<Long> preview(Connection c) throws SQLException {
        var result = new ArrayList<Long>();
        try (var q = c.prepareStatement(MATCH_BASE + " and t.deleted_at is null order by t.id"); var rows = q.executeQuery()) {
            while (rows.next()) if (matchesTemplate(rows.getString("title"), rows.getString("detail")))
                result.add(rows.getLong("id"));
        }
        return List.copyOf(result);
    }

    private static boolean matchesTemplate(String title, String detail) {
        if (title == null || detail == null || !detail.startsWith("演示任务：")) return false;
        int separator = title.indexOf(" · ");
        return separator > 0 && TITLE_PREFIXES.contains(title.substring(0, separator))
            && TITLE_TEMPLATES.contains(title.substring(separator + 3));
    }

    record Result(List<Long> archived, List<Long> alreadyArchived, int canceledReviews, int readNotifications) {}

    static Result apply(Connection c, List<Long> reviewedIds, long actorId, Instant now) throws SQLException {
        if (actorId <= 0 || reviewedIds.isEmpty() || reviewedIds.stream().anyMatch(id -> id <= 0)
            || new HashSet<>(reviewedIds).size() != reviewedIds.size())
            throw new IllegalArgumentException("Provide a founder ID and a unique list of reviewed positive task IDs");
        if (!c.getAutoCommit()) throw new IllegalArgumentException("The cleanup requires its own JDBC connection");
        verifyTransactionalTables(c);
        int originalIsolation = c.getTransactionIsolation();
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
        try {
            lockAndVerifyActor(c, actorId);
            var active = new ArrayList<Long>();
            var archived = new ArrayList<Long>();
            // Read all requested records under lock before changing any of them.
            try (var q = c.prepareStatement(MATCH_BASE + " and t.id=? for update")) {
                for (var id : reviewedIds.stream().sorted().toList()) {
                    q.setLong(1, id);
                    try (var rows = q.executeQuery()) {
                        if (!rows.next() || !matchesTemplate(rows.getString("title"), rows.getString("detail")))
                            throw new IllegalArgumentException("Task " + id + " no longer matches the legacy template; preview again");
                        (rows.getObject("deleted_at") == null ? active : archived).add(id);
                    }
                }
            }
            var result = archive(c, active, archived, actorId, now);
            c.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
            c.setTransactionIsolation(originalIsolation);
        }
    }

    private static void verifyTransactionalTables(Connection c) throws SQLException {
        if (!"MySQL".equalsIgnoreCase(c.getMetaData().getDatabaseProductName())) return;
        var required = new HashSet<>(Set.of("users", "dispatch_tasks", "task_assignees", "task_events", "task_reviews", "notifications"));
        try (var q = c.createStatement(); var rows = q.executeQuery(
            "select table_name,engine from information_schema.tables where table_schema=database()")) {
            while (rows.next()) if (required.remove(rows.getString(1)) && !"InnoDB".equalsIgnoreCase(rows.getString(2)))
                throw new SQLException("The cleanup requires InnoDB tables");
        }
        if (!required.isEmpty()) throw new SQLException("Required tables missing: " + required);
    }

    private static void lockAndVerifyActor(Connection c, long actorId) throws SQLException {
        boolean founder = false;
        // Match OrganizationGuard's lock order so task changes do not race the cleanup.
        try (var q = c.createStatement(); var rows = q.executeQuery("select id,role,disabled from users order by id for update")) {
            while (rows.next()) if (rows.getLong(1) == actorId)
                founder = "FOUNDER".equals(rows.getString(2)) && !rows.getBoolean(3);
        }
        if (!founder) throw new IllegalArgumentException("The audit actor must be an active founder");
    }

    private static Result archive(Connection c, List<Long> active, List<Long> archived, long actorId, Instant now) throws SQLException {
        var notificationTypes = String.join(",", TASK_NOTIFICATION_TYPES.stream().map(type -> "?").toList());
        int reviews = 0;
        int notifications = 0;
        try (var task = c.prepareStatement("""
                 update dispatch_tasks set deleted_at=?,deleted_by=?,updated_at=?,version=version+1
                 where id=? and deleted_at is null
                 """);
             var event = c.prepareStatement("insert into task_events(task_id,event_type,actor_id,note,created_at) values(?,'deleted',?,?,?)");
             var review = c.prepareStatement("update task_reviews set status='canceled',decided_at=? where task_id=? and status='pending'");
             var notification = c.prepareStatement("update notifications set read_at=? where task_id=? and read_at is null and type in (" + notificationTypes + ")")) {
            int typeColumn = 3;
            for (var type : TASK_NOTIFICATION_TYPES) notification.setString(typeColumn++, type);
            for (var id : active) {
                writeTime(task, 1, now); task.setLong(2, actorId); writeTime(task, 3, now); task.setLong(4, id);
                if (task.executeUpdate() != 1) throw new SQLException("Task changed during cleanup: " + id);
                event.setLong(1, id); event.setLong(2, actorId); event.setString(3, EVENT_NOTE); writeTime(event, 4, now);
                event.executeUpdate();
                writeTime(review, 1, now); review.setLong(2, id); reviews += review.executeUpdate();
                writeTime(notification, 1, now); notification.setLong(2, id); notifications += notification.executeUpdate();
            }
        }
        return new Result(List.copyOf(active), List.copyOf(archived), reviews, notifications);
    }

    private static void writeTime(PreparedStatement statement, int index, Instant now) throws SQLException {
        statement.setTimestamp(index, Timestamp.from(now), Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")));
    }
}
