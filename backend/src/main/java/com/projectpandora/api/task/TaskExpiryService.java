package com.projectpandora.api.task;

import com.projectpandora.api.notification.NotificationService;
import com.projectpandora.api.user.OrganizationGuard;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskExpiryService {
    private final JdbcTemplate db;
    private final OrganizationGuard organization;
    private final NotificationService notifications;
    public TaskExpiryService(JdbcTemplate db,OrganizationGuard organization,NotificationService notifications) {
        this.db=db;this.organization=organization;this.notifications=notifications;
    }
    @Scheduled(fixedDelayString="${pandora.tasks.expiry-delay-ms:15000}",initialDelayString="${pandora.tasks.expiry-delay-ms:15000}")
    @Transactional
    public void expirePendingCreationTasks() {
        organization.lock();
        var expired=db.query("select id,created_by,title from dispatch_tasks where approval_status='pending' and deleted_at is null and due_at<=?",
            (rs,row)->new Expired(rs.getLong("id"),rs.getLong("created_by"),rs.getString("title")),Timestamp.from(Instant.now()));
        for(var task:expired) {
            // The same organization lock serializes approval with this irreversible cleanup.
            db.update("delete from notifications where task_id=?",task.id());
            db.update("delete from content_label_sets where kind='task' and content_id=?",task.id());
            for(String table:java.util.List.of("task_notes","task_reviews","task_keywords","task_events","task_assignees"))
                db.update("delete from "+table+" where task_id=?",task.id());
            db.update("delete from dispatch_tasks where id=?",task.id());
            notifications.notifyUser(task.creator(),"task_creation_expired","任务申请已超时关闭",
                "「"+task.title()+"」在截止前未获批准，已自动拒绝并删除。",null);
        }
    }
    private record Expired(long id,long creator,String title) {}
}
