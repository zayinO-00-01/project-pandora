package com.projectpandora.api.task;

import com.projectpandora.api.notification.NotificationService;
import com.projectpandora.api.user.OrganizationGuard;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskExpiryService {
    private static final String EXPIRY_REASON = "超时关闭：截止前未获批准";

    private final TaskRepository tasks;
    private final TaskEventRepository events;
    private final OrganizationGuard organization;
    private final NotificationService notifications;

    public TaskExpiryService(TaskRepository tasks, TaskEventRepository events, OrganizationGuard organization, NotificationService notifications) {
        this.tasks = tasks;
        this.events = events;
        this.organization = organization;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString="${pandora.tasks.expiry-delay-ms:15000}",initialDelayString="${pandora.tasks.expiry-delay-ms:15000}")
    @Transactional
    public void expirePendingCreationTasks() {
        // Creation approval and expiry must read the task after taking the same lock.
        organization.lock();
        for (var task : tasks.findExpiredPendingCreationTasks(Instant.now())) {
            task.review("rejected", EXPIRY_REASON, null);
            events.save(new TaskEventEntity(task.getId(), TaskEventEntity.APPROVAL_EXPIRED, null, EXPIRY_REASON));
            notifications.notifyUser(task.getCreator().getId(), "task_creation_expired", "任务申请已超时关闭",
                "「" + task.getTitle() + "」在截止前未获批准，申请已自动关闭。", task.getId());
        }
    }
}
