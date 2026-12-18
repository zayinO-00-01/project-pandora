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

    private final TaskReviewRepository reviews;
    private final com.projectpandora.api.notification.NotificationRepository messages;
    private final com.fasterxml.jackson.databind.ObjectMapper json;

    public TaskExpiryService(TaskReviewRepository reviews, com.projectpandora.api.notification.NotificationRepository messages,
            com.fasterxml.jackson.databind.ObjectMapper json, TaskRepository tasks, TaskEventRepository events, OrganizationGuard organization, NotificationService notifications) {
        this.reviews=reviews;
        this.messages=messages;
        this.json=json;
        this.tasks = tasks;
        this.events = events;
        this.organization = organization;
        this.notifications = notifications;
    }

    boolean overdue(TaskEntity task,String payload,Instant now) {
        if(task.getDueAt()!=null && !task.getDueAt().isAfter(now)) return true;
        if(payload==null) return false;
        try {
            var due=json.readTree(payload).get("dueAt");
            return due!=null && !due.isNull() && !json.treeToValue(due,Instant.class).isAfter(now);
        } catch(com.fasterxml.jackson.core.JsonProcessingException ex) {
            return false;
        }
    }

    private void closed(TaskEntity task,Long applicant,String operation) {
        var reason="上级未在截止时间前批复「"+task.getTitle()+"」的"+operation+"申请，申请已自动关闭。";
        events.save(new TaskEventEntity(task.getId(),"review_expired",null,reason));
        notifications.notifyUser(applicant,"task_review_expired","申请超时未批复",reason,task.getId());
    }

    @Scheduled(fixedDelayString="${pandora.tasks.expiry-delay-ms:15000}",initialDelayString="${pandora.tasks.expiry-delay-ms:15000}")
    @Transactional
    public void expirePendingCreationTasks() {
        // Creation approval and expiry must read the task after taking the same lock.
        organization.lock();
        var now=Instant.now();
        for (var task : tasks.findExpiredPendingCreationTasks(now)) {
            task.review("rejected", EXPIRY_REASON, null);
            events.save(new TaskEventEntity(task.getId(), TaskEventEntity.APPROVAL_EXPIRED, null, EXPIRY_REASON));
            notifications.notifyUser(task.getCreator().getId(), "task_creation_expired", "任务申请已超时关闭",
                "「" + task.getTitle() + "」的创建申请上级未在截止时间前批复，申请已自动关闭。", task.getId());
        }
        for(var task:tasks.findByReviewStatusIn(java.util.List.of("pending_change","pending_delete","pending_done"))) {
            if(!overdue(task,task.getPendingChange(),now)) continue;
            String operation=switch(task.getReviewStatus()) {
                case "pending_change" -> "任务变更";
                case "pending_delete" -> "删除任务";
                default -> "完成任务";
            };
            if("pending_change".equals(task.getReviewStatus())) messages.deleteByTaskIdAndType(task.getId(),"change_pending");
            if("pending_done".equals(task.getReviewStatus()) && "done".equals(task.getStatus()))
                task.updateProgress("doing",null,task.getProgressNote());
            task.setPendingChange(null);
            task.setReviewStatus("none");
            task.setReviewReason(EXPIRY_REASON);
            closed(task,task.getCreator().getId(),operation);
        }
        for(var review:reviews.findByStatus("pending")) {
            var task=tasks.findById(review.taskId).orElse(null);
            if(task==null || task.isDeleted() || !overdue(task,review.payload,now)) continue;
            review.status="expired";
            review.decidedAt=now;
            messages.deleteByTaskIdAndTypeAndTitle(task.getId(),"task-review","任务待审核");
            closed(task,review.applicantId,TaskService.operationLabel(review.operation));
        }
        messages.clearOverdueRequests(now);
    }
}
