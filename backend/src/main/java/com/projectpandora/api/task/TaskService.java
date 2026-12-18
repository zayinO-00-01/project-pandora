package com.projectpandora.api.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.notification.NotificationService;
import com.projectpandora.api.security.AccessService;
import com.projectpandora.api.security.UserPrincipal;
import com.projectpandora.api.user.*;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class TaskService {
    private static final List<String> PENDING = List.of("pending_done","pending_change","pending_delete");
    private final TaskRepository tasks;
    private final com.projectpandora.api.label.ContentLabelStore contentLabels;
    private final UserRepository users;
    private final AccessService access;
    private final OrganizationGuard organization;
    private final TaskEventRepository events;
    private final NotificationService notifications;
    private final ObjectMapper json;
    private final com.projectpandora.api.label.LabelService labels;
    private final TaskKeywordRepository keywords;
    private final TaskReviewRepository keywordReviews;
    private final TaskNoteRepository notes;
    private final TaskExpiryService expiry;
    public TaskService(TaskExpiryService expiry,TaskRepository tasks,UserRepository users,AccessService access,OrganizationGuard organization,
            TaskEventRepository events,NotificationService notifications,ObjectMapper json,
            com.projectpandora.api.label.LabelService labels,TaskKeywordRepository keywords,TaskReviewRepository keywordReviews,TaskNoteRepository notes,com.projectpandora.api.label.ContentLabelStore contentLabels) {
        this.expiry=expiry;
        this.contentLabels=contentLabels;
        this.tasks=tasks;this.users=users;this.access=access;this.organization=organization;this.events=events;
        this.notifications=notifications;this.json=json;this.labels=labels;this.keywords=keywords;this.keywordReviews=keywordReviews;
        this.notes=notes;
    }
    public TaskResponse detail(Long id) {
        var me=access.assertBusiness();var task=activeTask(id);
        if(!canReadDetail(task,me)) throw new ApiException(403,"无权查看该任务");
        var expiryHistory = events.findByTaskIdAndEventTypeOrderByIdDesc(id, TaskEventEntity.APPROVAL_EXPIRED).stream()
            .map(event -> new TaskResponse.ApprovalExpiry(event.getCreatedAt(), event.getNote())).toList();
        var history=events.findTop12ByTaskIdAndEventTypeInOrderByIdDesc(id,
                List.of("completion_requested","completion_direct","completion_approved","completion_rejected","progress_approved","progress_direct"))
            .stream().map(event -> new TaskResponse.Milestone(event.getCreatedAt(),
                users.findById(event.getActorId()).map(TaskService::displayName).orElse("原成员"),
                switch(event.getEventType()) {
                    case "completion_requested" -> "提交完成申请";
                    case "completion_direct" -> "创始人直接完成任务";
                    case "completion_approved" -> "审核通过，任务已完成";
                    case "completion_rejected" -> "退回修改："+event.getNote();
                    case "progress_direct" -> "更新了任务进度";
                    default -> "进度汇报已审核通过";
                })).toList();
        return TaskResponse.from(task, expiryHistory, history);
    }
    public Optional<TaskResponse> readableDetail(Long id) {
        var me=access.assertBusiness();
        return tasks.findById(id).filter(task->!task.isDeleted() && canReadDetail(task,me)).map(TaskResponse::from);
    }
    private boolean canReadDetail(TaskEntity task,UserPrincipal me) {
        return normallyVisible(task,me) || ("pending".equals(task.getApprovalStatus()) && canReview(me.getId(),me.getRole(),task))
                || (PENDING.contains(task.getReviewStatus()) && me.getId().equals(reviewerFor(task)))
                || keywordReviews.findByTaskIdAndStatus(task.getId(),"pending").stream()
                .anyMatch(review->me.getId().equals(currentReviewerId(review)));
    }
    private boolean normallyVisible(TaskEntity task,UserPrincipal me) {
        if(!initialVisible(task,me.getId(),me.getRole())) return false;
        if(isParticipant(task,me.getId())) return true;
        // Member-task views also include an approved request to view one's current direct manager.
        for(var assignee:task.getAssignees()) {
            try {access.assertCanViewUserLogs(assignee.getId());return true;}
            catch(ApiException e) {if(e.getStatus()!=403) throw e;}
        }
        return false;
    }
    private boolean isParticipant(TaskEntity task,Long userId) {
        return task.getCreator().getId().equals(userId) || task.hasAssignee(userId);
    }
    private void assertNoteAccess(Long id) {
        var me=access.assertBusiness();var task=activeTask(id);
        if(!"approved".equals(task.getApprovalStatus())) throw new ApiException(409,"任务审批通过后才能使用备注");
        if(!normallyVisible(task,me)) throw new ApiException(403,"无权查看该任务备注");
    }
    public TaskNoteResponse note(Long id) {
        var me=access.assertBusiness();assertNoteAccess(id);
        return notes.findByTaskIdAndUserId(id,me.getId()).map(TaskNote::response).orElseGet(()->new TaskNoteResponse(id,"",null));
    }
    @Transactional
    public TaskNoteResponse saveNote(Long id,String content) {
        // Serialize first creation and permission checks with organization changes and task deletion.
        organization.lock();var me=access.assertBusiness();assertNoteAccess(id);
        if(content==null || content.length()>2000) throw new ApiException(400,"备注不能为空值且最多2000字");
        var note=notes.findByTaskIdAndUserId(id,me.getId()).orElseGet(()->new TaskNote(id,me.getId()));
        note.update(content.isBlank()?"":content);
        return notes.saveAndFlush(note).response();
    }
    @Transactional
    public List<TaskResponse> createBatch(List<CreateTaskRequest> requests) {
        if(requests.isEmpty() || requests.size()>100)throw new ApiException(400,"请选择1至100位责任人");
        if(requests.stream().anyMatch(r->r.assigneeIds()!=null && r.assigneeIds().size()!=1))
            throw new ApiException(400,"共享任务请使用单次创建");
        if(requests.stream().map(CreateTaskRequest::assigneeId).distinct().count()!=requests.size())throw new ApiException(400,"责任人不能重复");
        return requests.stream().map(this::create).toList();
    }
    public List<TaskResponse> list(Long userId) {
        var me=access.assertBusiness();
        if(userId!=null) {
            access.assertCanViewUserLogs(userId);
            return tasks.findByAssigneeIdOrderByCreatedAtDescIdDesc(userId,Pageable.unpaged()).stream()
                .filter(t->!t.isDeleted() && initialVisible(t,me.getId(),me.getRole())).map(TaskResponse::from).toList();
        }
        return authorizedTasks();
    }
    public List<TaskResponse> newest(int count) {
        return authorizedTasks().stream().filter(t->"approved".equals(t.approvalStatus())).limit(count).toList();
    }
    private boolean initialVisible(TaskEntity task,Long viewerId,Role role) {
        return "approved".equals(task.getApprovalStatus()) || task.getCreator().getId().equals(viewerId) || canReview(viewerId,role,task);
    }
    private List<TaskResponse> authorizedTasks() {
        var me=access.assertBusiness();
        return tasks.findOwnedOrCreated(me.getId(),Pageable.unpaged()).stream()
            .filter(t->initialVisible(t,me.getId(),me.getRole()))
            .map(TaskResponse::from).toList();
    }
    public List<TaskResponse> pendingApprovals() {
        var me=access.assertBusiness();
        if(!AccessService.isLeader(me.getRole()))throw new ApiException(403,"仅管理人员可查看审批列表");
        return tasks.findPendingTasksForManager(me.getId()).stream()
            .filter(task->canReview(me.getId(),me.getRole(),task)).map(TaskResponse::from).toList();
    }
    /** Tasks whose pending review belongs to the current user. */
    public List<TaskResponse> reviews() {
        var me=access.assertBusiness();
        if(!AccessService.isLeader(me.getRole()))throw new ApiException(403,"仅管理人员可查看审批列表");
        return tasks.findByReviewStatusIn(PENDING).stream()
            .filter(t->{Long r=reviewerFor(t);return r!=null && r.equals(me.getId());})
            .map(TaskResponse::from).toList();
    }
    @Transactional
    public TaskResponse create(CreateTaskRequest request) {
        organization.lock();var me=access.assertBusiness();
        var people=assigneeIds(request).stream().map(id->users.findById(id)
            .orElseThrow(()->new ApiException(404,"责任人不存在"))).toList();
        people.forEach(access::assertCanDispatch);
        boolean self=people.size()==1 && me.getId().equals(request.assigneeId());
        var creator=users.findById(me.getId()).orElseThrow(()->new ApiException(401,"账号不可用，请重新登录"));
        if(me.getRole()!=Role.FOUNDER && managerFor(creator)==null)
            throw new ApiException(400,"创建任务需要有效直属上级审批，请联系管理员配置直属上级");
        assertTaskTimes(request);
        var task=new TaskEntity(request,creator,people);
        var requestedLabels=request.labelIds()==null?null:contentLabels.validate("task",null,request.labelIds());
        if(request.labelIds()==null) task.setLabel(labels.resolve(request.labelId(),null));
        if(me.getRole()!=Role.FOUNDER) task.requireApproval();
        tasks.saveAndFlush(task);
        if(requestedLabels!=null) {
            applyLabels(task,requestedLabels);
            tasks.flush();
        }
        logEvent(task.getId(),"created",me.getId(),self?"自主创建任务":"创建派发任务");
        if("pending".equals(task.getApprovalStatus())) notifyUser(creator.getManagerId(),me.getId(),"task_approval_pending","任务创建待你审批",
            displayName(creator)+" 提交任务「"+task.getTitle()+"」，请审批。",task.getId());
        else notifyAssignment(task,me.getId());
        return TaskResponse.from(task);
    }
    private Set<Long> assigneeIds(CreateTaskRequest request) {
        var ids=new LinkedHashSet<Long>();
        ids.add(request.assigneeId());
        if(request.assigneeIds()!=null) {
            ids.addAll(request.assigneeIds());
            if(ids.size()!=request.assigneeIds().size() || new HashSet<>(request.assigneeIds()).size()!=ids.size())
                throw new ApiException(400,"责任人不能重复，且列表必须包含主责任人");
        }
        return ids;
    }
    private void assertTaskTimes(CreateTaskRequest request) {
        assertSchedule(request.startAt(),request.dueAt());
    }
    private boolean scheduleChanged(TaskEntity task,Instant start,Instant due) {
        return !Objects.equals(task.getStartAt(),start) || !Objects.equals(task.getDueAt(),due);
    }
    private void assertSchedule(Instant start,Instant due) {
        if(start==null)throw new ApiException(400,"请选择开始时间");
        if(due==null)throw new ApiException(400,"请选择截止时间");
        if(start.isAfter(due))throw new ApiException(400,"截止时间不能早于开始时间");
        if(due.isBefore(Instant.now()))
            throw new ApiException(400,"截止时间不能早于当前时间");
    }
    public record ScheduleChange(@jakarta.validation.constraints.NotNull Instant dueAt,Instant startAt) {}
    @Transactional
    public TaskResponse reschedule(Long id,ScheduleChange change) {
        organization.lock();var me=access.assertBusiness();var task=activeTask(id);
        assertCanReschedule(task,me.getId(),me.getRole());
        noPending(task);
        if(task.getStartAt()!=null && change.startAt()!=null && !task.getStartAt().equals(change.startAt()))
            throw new ApiException(400,"请到任务详情修改已有的开始时间");
        Instant start=task.getStartAt()!=null?task.getStartAt():change.startAt();
        assertSchedule(start,change.dueAt());
        if(Objects.equals(start,task.getStartAt()) && change.dueAt().equals(task.getDueAt()))return TaskResponse.from(task);
        if(me.getRole()==Role.FOUNDER){
            applySchedule(task,new ScheduleChange(change.dueAt(),start));
            logEvent(id,"reschedule_approved",me.getId(),"创始人直接修改截止时间");
            notifyParticipants(task,me.getId(),"task","任务已改期",task.getTitle());
            return TaskResponse.from(tasks.saveAndFlush(task));
        }
        var applicant=users.findById(me.getId()).orElseThrow(()->new ApiException(401,"账号不可用，请重新登录"));
        request(task,applicant,"RESCHEDULE",new ScheduleChange(change.dueAt(),start));
        return TaskResponse.from(task);
    }
    private void assertCanReschedule(TaskEntity task,Long userId,Role role) {
        if(role!=Role.FOUNDER && !isParticipant(task,userId))
            throw new ApiException(403,"仅创建人、责任人和创始人可申请改期");
        if(!"approved".equals(task.getApprovalStatus()))throw new ApiException(409,"任务审批通过后才能改期");
    }
    private void applySchedule(TaskEntity task,ScheduleChange input) {
        task.applyDefinition(task.getTitle(),task.getDetail(),task.getPriority(),input.dueAt(),input.startAt());
    }

    private void notifyAssignment(TaskEntity task,Long actor) {
        var assignees=task.getAssignees();
        for(var assignee:assignees) {
            if(assignees.size()>1 || !actor.equals(assignee.getId()))
                notifications.notifyUser(assignee.getId(),"task_assigned","收到新任务",displayName(task.getCreator())+" 给你分配了任务「"+task.getTitle()+"」，请查看。",task.getId());
        }
    }
    @Transactional
    public TaskResponse review(Long id,TaskApprovalRequest request) {
        organization.lock();var me=access.assertBusiness();var task=activeTask(id);
        if(!canReview(me.getId(),me.getRole(),task)) throw new ApiException(403,"仅创建人的当前直属上级可以审批任务");
        if(!"pending".equals(task.getApprovalStatus())) throw new ApiException(409,"任务已审批，不能重复操作");
        if("approved".equals(request.decision()))assertSchedule(task.getStartAt(),task.getDueAt());
        requireLiveReview(task,null);
        task.review(request.decision(),request.note(),me.getId());
        logEvent(id,"approval_"+request.decision(),me.getId(),request.note());
        notifyUser(task.getCreator().getId(),me.getId(),"task_approval_"+request.decision(),"任务创建审批结果",
            "「"+task.getTitle()+"」"+("approved".equals(request.decision())?"已通过审批":"未通过审批")+"。",id);
        if("approved".equals(request.decision())) notifyAssignment(task,me.getId());
        return TaskResponse.from(tasks.saveAndFlush(task));
    }
    private boolean canReview(Long reviewerId,Role reviewerRole,TaskEntity task) {
        return validManager(reviewerId,reviewerRole,task.getCreator());
    }
    private UserEntity managerFor(UserEntity applicant) {
        var manager=applicant.getManagerId()==null?null:users.findById(applicant.getManagerId()).orElse(null);
        return manager!=null && access.isActiveBusiness(manager) && validManager(manager.getId(),manager.getRole(),applicant)?manager:null;
    }
    private boolean validManager(Long reviewerId,Role reviewerRole,UserEntity author) {
        return access.isActiveBusiness(author) && reviewerRole!=Role.ADMIN && !reviewerId.equals(author.getId())
            && reviewerId.equals(author.getManagerId()) && AccessService.rank(reviewerRole)>AccessService.rank(author.getRole());
    }
    @Transactional
    public TaskResponse requestCompletion(Long id) {
        organization.lock();
        var me=access.assertBusiness();
        var task=activeTask(id);
        if(!me.getId().equals(task.getCreator().getId())) throw new ApiException(403,"仅任务创建人可以申请完成");
        noPending(task);
        if(!"approved".equals(task.getApprovalStatus()) || "done".equals(task.getStatus()))
            throw new ApiException(409,"当前任务不能申请完成");
        if(task.getStartAt()==null || task.getStartAt().isAfter(Instant.now()))
            throw new ApiException(409,"请先设置开始时间并等待任务开始");
        requireLiveReview(task,null);
        if (me.getRole() == Role.FOUNDER) {
            task.updateProgress("done", 100, task.getProgressNote());
            task.setReviewStatus("none");
            task.setReviewReason(null);
            task.setReviewedBy(null);
            task.setLifecycleReviewedAt(Instant.now());
            logEvent(id, "completion_direct", me.getId(), "创始人直接完成任务");
            notifyParticipants(task, me.getId(), "task", "任务已完成", "创始人已完成任务「" + task.getTitle() + "」。");
            return TaskResponse.from(tasks.saveAndFlush(task));
        }
        var manager=reviewer(task.getCreator());
        task.setReviewStatus("pending_done");
        task.setReviewReason(null);
        task.setReviewedBy(null);
        task.setLifecycleReviewedAt(null);
        logEvent(id,"completion_requested",me.getId(),"提交完成申请");
        notifyUser(manager.getId(),me.getId(),"done_pending","任务完成待审核",
            "「"+task.getTitle()+"」任务已完成，请审核。提交人："+displayName(task.getCreator()),id);
        return TaskResponse.from(task);
    }

    @Transactional
    public TaskResponse updateProgress(Long id,ProgressRequest request) {
        organization.lock();var me=access.assertBusiness();var task=activeTask(id);
        if(!task.hasAssignee(me.getId())) throw new ApiException(403,"只有责任人可以更新进度");
        if(!"approved".equals(task.getApprovalStatus())) throw new ApiException(409,"任务审批通过后才能更新进度");
        noPending(task);
        String state=request.resolvedStatus();
        if("done".equals(state) || "done".equals(task.getStatus())) throw new ApiException(409,"完成任务须由创建人提交上级审核");
        if(me.getRole()==Role.FOUNDER) {
            applyProgress(task,new ProgressRequest(request.progress(),request.progressNote(),state),me.getId());
            logEvent(id,"progress_direct",me.getId(),"创始人本人更新进度");
            notifyParticipants(task,me.getId(),"task","任务进度已更新",task.getTitle());
            return TaskResponse.from(tasks.saveAndFlush(task));
        }
        request(task,users.findById(me.getId()).orElseThrow(),"PROGRESS",new ProgressRequest(request.progress(),request.progressNote(),state));
        return TaskResponse.from(task);
    }
    private void applyProgress(TaskEntity task,ProgressRequest progress,Long reviewer) {
        if("done".equals(progress.resolvedStatus()) || "done".equals(task.getStatus())) throw new ApiException(409,"请退回旧进度申请，由创建人重新申请完成");
        task.updateProgress(progress.resolvedStatus(),progress.progress(),progress.progressNote());
        task.setReviewStatus("none");task.setReviewReason(null);task.setReviewedBy(reviewer);task.setLifecycleReviewedAt(Instant.now());
    }
    @Transactional
    public TaskResponse requestChange(Long id,CreateTaskRequest request) {
        organization.lock();var me=access.assertBusiness();var task=activeTask(id);
        boolean creator=task.getCreator().getId().equals(me.getId());
        if(!creator && me.getRole()!=Role.FOUNDER) throw new ApiException(403,"只有创建人或创始人可以修改任务");
        if(!creator && !"approved".equals(task.getApprovalStatus())) throw new ApiException(403,"未生效任务仅申请人可以编辑");
        if(!task.getAssignee().getId().equals(request.assigneeId())
                || (request.assigneeIds()!=null && !assigneeIds(request).equals(assigneeIds(task))))
            throw new ApiException(400,"变更不能修改责任人");
        if("pending".equals(task.getApprovalStatus())) throw new ApiException(409,"请先撤回创建申请再编辑");
        if(scheduleChanged(task,request.startAt(),request.dueAt()) ||
                !"approved".equals(task.getApprovalStatus()))assertTaskTimes(request);
        noPending(task);
        var requestedLabels=requestedLabelIds(task,request.labelId(),request.labelIds());
        if(!"approved".equals(task.getApprovalStatus())) {
            if(me.getRole()!=Role.FOUNDER && managerFor(task.getCreator())==null) throw new ApiException(400,"创建任务需要有效直属上级审批");
            task.applyDefinition(request.title(),request.detail(),request.priority(),request.dueAt(),request.startAt());
            applyLabels(task,requestedLabels);
            if(me.getRole()==Role.FOUNDER) task.review("approved","创始人重新提交",me.getId());
            else {task.requireApproval();notifyUser(task.getCreator().getManagerId(),me.getId(),"task_approval_pending","任务创建待你审批",task.getTitle(),id);}
            logEvent(id,"approval_resubmitted",me.getId(),"编辑后重新提交创建申请");
        } else if(me.getRole()==Role.FOUNDER) {
            task.applyDefinition(request.title(),request.detail(),request.priority(),request.dueAt(),request.startAt());
            applyLabels(task,requestedLabels);
            task.setReviewStatus("none");task.setReviewReason(null);task.setReviewedBy(me.getId());task.setLifecycleReviewedAt(Instant.now());
            logEvent(id,"approved",me.getId(),"创始人直接修改任务");
            notifyParticipants(task,me.getId(),"task","任务已更新",task.getTitle());
        } else {
            var manager=reviewer(task.getCreator());
            requireLiveReview(task,null);
            task.setPendingChange(payloadJson(request));task.setReviewStatus("pending_change");task.setReviewReason(null);
            logEvent(id,"review_requested",me.getId(),"提交任务变更待直属上级审核");
            notifyUser(manager.getId(),me.getId(),"change_pending","变更待你审核",displayName(task.getCreator())+" 申请修改「"+task.getTitle()+"」，请审核。",id);
        }
        return TaskResponse.from(tasks.saveAndFlush(task));
    }
    @Transactional
    public TaskResponse withdraw(Long id) {
        organization.lock();var me=access.assertBusiness();var task=activeTask(id);
        if(!task.getCreator().getId().equals(me.getId())) throw new ApiException(403,"仅申请人可以撤回");
        if("pending".equals(task.getApprovalStatus())) task.withdrawApproval();
        else if("pending_change".equals(task.getReviewStatus())) {task.setPendingChange(null);task.setReviewStatus("none");task.setReviewReason("申请已撤回");}
        else throw new ApiException(409,"没有可撤回的创建或内容变更申请");
        logEvent(id,"canceled",me.getId(),"申请人撤回任务申请");
        notifyUser(task.getCreator().getManagerId(),me.getId(),"task_withdrawn","任务申请已撤回",task.getTitle(),id);
        return TaskResponse.from(tasks.saveAndFlush(task));
    }
    @Transactional
    public TaskResponse approve(Long id,ReviewRequest request) {
        organization.lock();var me=access.assertBusiness();
        var task=activeTask(id);
        String rs=task.getReviewStatus();
        if(!rs.startsWith("pending_")) throw new ApiException(400,"当前没有待审事项");
        assertReviewer(task,me.getId());
        requireLiveReview(task,task.getPendingChange());
        String note=request==null?null:request.note();
        switch(rs) {
            case "pending_done" -> {task.updateProgress("done",100,task.getProgressNote());task.setReviewStatus("approved");}
            case "pending_change" -> {applyPendingChange(task);task.setReviewStatus("none");}
            case "pending_delete" -> {softDelete(task,me.getId());task.setReviewStatus("approved");}
            default -> {}
        }
        task.setReviewReason(note);task.setReviewedBy(me.getId());task.setLifecycleReviewedAt(Instant.now());
        logEvent(id,"pending_done".equals(rs)?"completion_approved":"approved",me.getId(),note==null||note.isBlank()?"审核通过":note);
        switch(rs) {
            case "pending_done" -> notifyParticipants(task,me.getId(),"done_approved","验收通过",
                "你的任务「"+task.getTitle()+"」已通过验收。");
            case "pending_change" -> notifyParticipants(task,me.getId(),"change_approved","变更已通过",
                "「"+task.getTitle()+"」的修改已通过。");
            case "pending_delete" -> notifyParticipants(task,me.getId(),"delete_approved","删除已通过",
                "「"+task.getTitle()+"」的删除申请已通过。");
            default -> {}
        }
        return TaskResponse.from(tasks.saveAndFlush(task));
    }
    @Transactional
    public TaskResponse reject(Long id,ReviewRequest request) {
        organization.lock();var me=access.assertBusiness();
        if(request==null||request.note()==null||request.note().isBlank()) throw new ApiException(400,"请填写驳回理由");
        var task=activeTask(id);
        String rs=task.getReviewStatus();
        if(!rs.startsWith("pending_")) throw new ApiException(400,"当前没有待审事项");
        assertReviewer(task,me.getId());
        requireLiveReview(task,task.getPendingChange());
        switch(rs) {
            case "pending_done" -> {if("done".equals(task.getStatus())) task.updateProgress("doing",null,task.getProgressNote());task.setReviewStatus("rejected");}
            case "pending_change" -> {task.setPendingChange(null);task.setReviewStatus("none");}
            case "pending_delete" -> task.setReviewStatus("none");
            default -> {}
        }
        task.setReviewReason(request.note());task.setReviewedBy(me.getId());task.setLifecycleReviewedAt(Instant.now());
        logEvent(id,"pending_done".equals(rs)?"completion_rejected":"rejected",me.getId(),request.note());
        switch(rs) {
            case "pending_done" -> notifyParticipants(task,me.getId(),"done_rejected","验收被驳回",
                "你的任务「"+task.getTitle()+"」被驳回："+request.note());
            case "pending_change" -> notifyUser(task.getCreator().getId(),me.getId(),"change_rejected","变更被驳回",
                "「"+task.getTitle()+"」的修改被驳回："+request.note(),task.getId());
            case "pending_delete" -> notifyUser(task.getCreator().getId(),me.getId(),"delete_rejected","删除被驳回",
                "「"+task.getTitle()+"」的删除申请被驳回："+request.note(),task.getId());
            default -> {}
        }
        return TaskResponse.from(tasks.saveAndFlush(task));
    }
    @Transactional
    public void delete(Long id) {
        organization.lock();var me=access.assertBusiness();
        var task=activeTask(id);
        if(me.getRole()==Role.FOUNDER) {
            softDelete(task,me.getId());task.setReviewStatus("approved");
            logEvent(id,"deleted",me.getId(),"创始人删除任务");
            if("approved".equals(task.getApprovalStatus())) notifyAssignees(task,me.getId(),"task_deleted","任务已删除",
                "任务「"+task.getTitle()+"」已被创始人删除。");
            tasks.saveAndFlush(task);return;
        }
        if(!task.getCreator().getId().equals(me.getId())) throw new ApiException(403,"只有派发人或创始人可以删除任务");
        noPending(task);
        boolean untouched="none".equals(task.getReviewStatus()) && "todo".equals(task.getStatus())
            && (task.getProgress()==null || task.getProgress()==0)
            && (task.getProgressNote()==null || task.getProgressNote().isBlank());
        if(untouched) {
            softDelete(task,me.getId());
            logEvent(id,"deleted",me.getId(),"删除未开始的任务");
            if("approved".equals(task.getApprovalStatus())) notifyAssignees(task,me.getId(),"task_deleted","任务已删除",
                "任务「"+task.getTitle()+"」已被派发人删除。");
            tasks.saveAndFlush(task);return;
        }
        Long reviewer=superiorOf(task.getCreator());
        if(reviewer==null) {
            softDelete(task,me.getId());task.setReviewStatus("approved");
            logEvent(id,"deleted",me.getId(),"无上级可审，自动删除");
            if("approved".equals(task.getApprovalStatus())) notifyAssignees(task,me.getId(),"task_deleted","任务已删除",
                "任务「"+task.getTitle()+"」已被删除。");
            tasks.saveAndFlush(task);return;
        }
        requireLiveReview(task,null);
        task.setReviewStatus("pending_delete");task.setReviewReason(null);
        logEvent(id,"review_requested",me.getId(),"提交删除待上级审核");
        notifyUser(reviewer,me.getId(),"delete_pending","删除待你审核",
            displayName(task.getCreator())+" 申请删除「"+task.getTitle()+"」，请审核。",task.getId());
        tasks.saveAndFlush(task);
    }
    private TaskEntity activeTask(Long id) {
        var task=tasks.findById(id).orElseThrow(()->new ApiException(404,"任务不存在"));
        if(task.isDeleted()) throw new ApiException(404,"任务不存在");
        return task;
    }
    private Long completionReviewer(TaskEntity task) {
        // Legacy submissions were already marked done and routed through the assignee.
        var manager=managerFor("done".equals(task.getStatus()) ? task.getAssignee() : task.getCreator());
        return manager==null?null:manager.getId();
    }
    private Long reviewerFor(TaskEntity task) {
        return switch(task.getReviewStatus()) {
            case "pending_done" -> completionReviewer(task);
            case "pending_change" -> {var manager=managerFor(task.getCreator());yield manager==null?null:manager.getId();}
            case "pending_delete" -> superiorOf(task.getCreator());
            default -> null;
        };
    }
    private void assertReviewer(TaskEntity task,Long meId) {
        Long reviewer=reviewerFor(task);
        if(reviewer==null) throw new ApiException(403,"当前没有有效审核人，请联系管理员配置直属上级");
        if(!reviewer.equals(meId) && !("pending_delete".equals(task.getReviewStatus()) && access.currentUser().getRole()==Role.FOUNDER))
            throw new ApiException(403,"无权审核该任务");
    }
    private Long superiorOf(UserEntity creator) {
        Long mid=creator.getManagerId();
        Set<Long> seen=new HashSet<>();
        while(mid!=null && seen.add(mid)) {
            var m=users.findById(mid).orElse(null);
            if(m==null) break;
            if(access.isActiveBusiness(m)) return m.getId();
            mid=m.getManagerId();
        }
        return users.findAll().stream()
            .filter(access::isActiveBusiness)
            .filter(u->u.getRole()==Role.FOUNDER)
            .filter(u->!u.getId().equals(creator.getId()))
            .map(UserEntity::getId).findFirst().orElse(null);
    }
    private void applyPendingChange(TaskEntity task) {
        String pending=task.getPendingChange();
        if(pending==null) return;
        try {
            var p=json.readValue(pending,TaskChangePayload.class);
            if(scheduleChanged(task,p.startAt(),p.dueAt()))assertSchedule(p.startAt(),p.dueAt());
            task.applyDefinition(p.title(),p.detail(),p.priority(),p.dueAt(),p.startAt());
            applyLabels(task,requestedLabelIds(task,p.labelId(),p.labelIds()));
        } catch(ApiException e) { throw e; }
          catch(Exception e) { throw new ApiException(500,"待审变更数据损坏"); }
        task.setPendingChange(null);
    }
    private String payloadJson(CreateTaskRequest r) {
        try { return json.writeValueAsString(new TaskChangePayload(r.title(),r.detail(),r.priority(),r.dueAt(),r.labelId(),r.startAt(),r.labelIds())); }
        catch(Exception e) { throw new ApiException(500,"无法保存变更"); }
    }
    private void logEvent(Long taskId,String type,Long actorId,String note) {
        events.save(new TaskEventEntity(taskId,type,actorId,note));
    }
    private Set<Long> assigneeIds(TaskEntity task) {
        return task.getAssignees().stream().map(UserEntity::getId)
            .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }
    private Set<Long> participantIds(TaskEntity task) {
        var recipients=assigneeIds(task);
        recipients.add(task.getCreator().getId());
        return recipients;
    }
    private void notifyAssignees(TaskEntity task,Long actor,String type,String title,String body) {
        assigneeIds(task).forEach(id->notifyUser(id,actor,type,title,body,task.getId()));
    }
    private void notifyParticipants(TaskEntity task,Long actor,String type,String title,String body) {
        participantIds(task).forEach(id->notifyUser(id,actor,type,title,body,task.getId()));
    }
    private void notifyUser(Long recipient,Long actor,String type,String title,String body,Long taskId) {
        if(recipient==null || recipient.equals(actor)) return;
        notifications.notifyUser(recipient,type,title,body,taskId);
    }
    private static String displayName(UserEntity u) {
        return u.getDisplayName()==null||u.getDisplayName().isBlank()?u.getUsername():u.getDisplayName();
    }
    private UserEntity reviewer(UserEntity applicant){
        if(applicant.getManagerId()==null)throw new ApiException(409,"未配置直属上级，无法提交审核；请联系管理员设置审核上级");
        return users.findById(applicant.getManagerId()).filter(access::isActiveBusiness).filter(u->validManager(u.getId(),u.getRole(),applicant)).orElseThrow(()->new ApiException(409,"直属上级不可用，请联系管理员"));
    }
    private TaskEntity task(Long id){return tasks.findById(id).filter(t->!t.isDeleted()).orElseThrow(()->new ApiException(404,"任务不存在"));}
    private void requireLiveReview(TaskEntity task,String payload) {
        if(expiry.overdue(task,payload,Instant.now()))throw new ApiException(409,"已过截止时间，无法继续审核");
    }
    private void noPending(TaskEntity task){if(PENDING.contains(task.getReviewStatus()) || keywordReviews.existsByTaskIdAndStatus(task.getId(),"pending"))throw new ApiException(409,"任务已有待审核变更，请先完成审核");}
    private void request(TaskEntity task,UserEntity applicant,String operation,Object payload){
        if(!Set.of("KEYWORD_EDIT","KEYWORD_DELETE","PROGRESS","RESCHEDULE","LABELS").contains(operation)) throw new ApiException(400,"未知任务审核操作");
        noPending(task);var manager=reviewer(applicant);var review=new TaskReview();review.taskId=task.getId();review.applicantId=applicant.getId();review.reviewerId=manager.getId();review.operation=operation;review.baseVersion=task.getVersion();
        try{review.payload=json.writeValueAsString(payload);}catch(Exception e){throw new ApiException(400,"变更内容无效");}
        requireLiveReview(task,review.payload);
        keywordReviews.saveAndFlush(review);logEvent(task.getId(),"review_requested",applicant.getId(),operationLabel(operation));notifications.send(manager.getId(),"任务待审核",displayName(applicant)+" 提交了"+operationLabel(operation)+"："+task.getTitle(),"task-review",task.getId());
    }
    static String operationLabel(String operation){return switch(operation){case "CREATE"->"创建任务";case "EDIT"->"编辑任务";case "DELETE"->"删除任务";case "KEYWORD_EDIT"->"修改他人关键词";case "KEYWORD_DELETE"->"删除他人关键词";case "RESCHEDULE"->"任务改期";case "LABELS"->"修改任务标签";default->"更新进度";};}
    private void participant(TaskEntity task,UserEntity me){
        if(!"approved".equals(task.getApprovalStatus()))throw new ApiException(409,"任务需先获批才能协作制定关键词");
        if(me.getRole()!=Role.FOUNDER && !isParticipant(task,me.getId()))throw new ApiException(403,"仅任务创建人和执行人可协作制定关键词");
    }
    private String keywordText(String input){
        var text=input==null?"":input.strip();
        if(text.isEmpty() || text.length()>24 || text.codePoints().anyMatch(Character::isISOControl))throw new ApiException(400,"关键词需为1至24个字，不能包含换行或控制字符");
        return text;
    }
    private void uniqueKeyword(TaskEntity task,String text,Long except){
        if(task.getKeywords().stream().anyMatch(k->!k.getId().equals(except) && k.getText().equalsIgnoreCase(text)))throw new ApiException(409,"此任务已有相同关键词");
    }
    @Transactional public String addKeyword(Long id,String input){
        organization.lock();var me=users.findById(access.assertBusiness().getId()).orElseThrow();var task=task(id);participant(task,me);noPending(task);
        var text=keywordText(input);uniqueKeyword(task,text,null);
        if(task.getKeywords().size()>=12)throw new ApiException(400,"每个任务最多12个关键词");
        var keyword=keywords.saveAndFlush(new TaskKeyword(id,me.getId(),text));task.getKeywords().add(keyword);task.touch();tasks.saveAndFlush(task);
        keywordNotice(task,me,"新增关键词："+text);return "关键词已添加";
    }
    public record LabelChange(List<Long> labelIds) {}
    public record LabelChangeResult(List<Long> labelIds,String status) {}
    @Transactional
    public LabelChangeResult changeLabels(Long id,List<Long> ids) {
        organization.lock();var me=access.assertBusiness();
        var task=tasks.findById(id).filter(t->!t.isDeleted()).orElseThrow(()->new ApiException(403,"无权修改此内容标签"));
        boolean effective="approved".equals(task.getApprovalStatus());
        if(!(isParticipant(task,me.getId()) || (effective && me.getRole()==Role.FOUNDER)) || !canReadDetail(task,me))
            throw new ApiException(403,"无权修改此内容标签");
        var requested=contentLabels.validate("task",id,ids);
        var current=contentLabels.ids("task",id);
        if(new HashSet<>(current).equals(new HashSet<>(requested)))return new LabelChangeResult(current,"applied");
        noPending(task);
        if(effective && me.getRole()!=Role.FOUNDER) {
            request(task,users.findById(me.getId()).orElseThrow(),"LABELS",new LabelChange(requested));
            return new LabelChangeResult(current,"pending");
        }
        applyLabels(task,requested);
        tasks.flush();
        if(effective) {
            logEvent(id,"labels_approved",me.getId(),"创始人直接修改任务标签");
            notifyParticipants(task,me.getId(),"task","任务标签已更新",task.getTitle());
        }
        return new LabelChangeResult(requested,"applied");
    }
    private List<Long> requestedLabelIds(TaskEntity task,Long legacyId,List<Long> ids) {
        if(ids!=null)return contentLabels.validate("task",task.getId(),ids);
        Long prior=task.getLabel()==null?null:task.getLabel().getId();
        if(legacyId==null || legacyId.equals(prior) || (legacyId==0 && prior==null))return null;
        // A legacy client changes the single label it knows about; leave other selected labels in place.
        var requested=new LinkedHashSet<Long>();
        if(legacyId!=0)requested.add(legacyId);
        contentLabels.ids("task",task.getId()).stream().filter(id->!id.equals(prior)).forEach(requested::add);
        return contentLabels.validate("task",task.getId(),List.copyOf(requested));
    }
    private void applyLabels(TaskEntity task,List<Long> ids) {
        if(ids==null)return;
        contentLabels.save("task",task.getId(),ids);
        task.setLabel(ids.isEmpty()?null:labels.find(ids.get(0)).orElseThrow());
        task.touch();
    }
    public record KeywordChange(Long keywordId,String keywordBefore,String keywordText,boolean remove) {}
    @Transactional public String changeKeyword(Long id,Long keywordId,String input,boolean remove){
        organization.lock();var me=users.findById(access.assertBusiness().getId()).orElseThrow();var task=task(id);participant(task,me);noPending(task);
        var keyword=task.getKeywords().stream().filter(k->k.getId().equals(keywordId)).findFirst().orElseThrow(()->new ApiException(404,"关键词不存在"));
        var text=remove?"":keywordText(input);if(!remove)uniqueKeyword(task,text,keywordId);
        var change=new KeywordChange(keywordId,keyword.getText(),text,remove);
        if(me.getRole()==Role.FOUNDER || keyword.getCreatedBy().equals(me.getId())){
            applyKeyword(task,change);tasks.saveAndFlush(task);keywordNotice(task,me,(remove?"删除关键词：":"修改关键词：")+keyword.getText());return remove?"关键词已删除":"关键词已更新";
        }
        request(task,users.findById(me.getId()).orElseThrow(),remove?"KEYWORD_DELETE":"KEYWORD_EDIT",change);return "关键词变更已提交直属上级审核，批准前保留原词";
    }
    private void applyKeyword(TaskEntity task,KeywordChange change){
        var keyword=task.getKeywords().stream().filter(k->k.getId().equals(change.keywordId())).findFirst().orElseThrow(()->new ApiException(409,"关键词已变化，请重新提交"));
        if(!keyword.getText().equals(change.keywordBefore()))throw new ApiException(409,"关键词已变化，请重新提交");
        if(change.remove()){task.getKeywords().remove(keyword);keywords.delete(keyword);keywords.flush();}
        else {var text=keywordText(change.keywordText());uniqueKeyword(task,text,keyword.getId());keyword.setText(text);keywords.saveAndFlush(keyword);}
        task.touch();
    }
    private void keywordNotice(TaskEntity task,UserEntity me,String message){
        var recipients=participantIds(task);recipients.remove(me.getId());
        recipients.forEach(id->notifications.send(id,"任务关键词已更新",task.getTitle()+" · "+message,"task",task.getId()));
    }
    public record ReviewResponse(Long id,Long taskId,String taskTitle,Long applicantId,String applicantName,Long reviewerId,String reviewerName,String operation,String payload,String status,java.time.Instant createdAt,java.time.Instant decidedAt) {}
    private Long currentReviewerId(TaskReview review) {
        var applicant=users.findById(review.applicantId).orElse(null);var manager=applicant==null?null:managerFor(applicant);
        return manager==null?null:manager.getId();
    }
    private ReviewResponse response(TaskReview review) {
        Long reviewerId="pending".equals(review.status)?currentReviewerId(review):review.reviewerId;
        return new ReviewResponse(review.id,review.taskId,tasks.findById(review.taskId).map(TaskEntity::getTitle).orElse("已删除任务"),review.applicantId,
            users.findById(review.applicantId).map(TaskService::displayName).orElse(""),reviewerId,reviewerId==null?"":users.findById(reviewerId).map(TaskService::displayName).orElse(""),
            review.operation,readablePayload(review.payload),review.status,review.createdAt,review.decidedAt);
    }
    public List<ReviewResponse> keywordReviews() {
        var me=access.assertBusiness();
        return keywordReviews.findAll().stream()
            .filter(r->r.applicantId.equals(me.getId()) || ("pending".equals(r.status)?me.getId().equals(currentReviewerId(r)):r.reviewerId.equals(me.getId())))
            .sorted(Comparator.comparing((TaskReview r)->r.createdAt).reversed().thenComparing(r->r.id,Comparator.reverseOrder()))
            .map(this::response).toList();
    }
    private String readablePayload(String payload){
        try {var data=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(payload);
            if(data.hasNonNull("assigneeId"))users.findById(data.get("assigneeId").asLong()).ifPresent(u->data.put("assigneeName",displayName(u)));
            if(data.hasNonNull("labelId")){long id=data.get("labelId").asLong();if(id==0)data.put("labelName","不使用标签");else labels.find(id).ifPresent(label->{data.put("labelName",label.getName());data.put("labelColor",label.getColor());});}
            if(data.path("labelIds").isArray()){
                var names=data.putArray("labelNames");
                data.get("labelIds").forEach(id->labels.find(id.asLong()).ifPresent(label->names.add(label.getName())));
            }
            return json.writeValueAsString(data);
        }catch(Exception e){return payload;}
    }
    @Transactional public ReviewResponse decide(Long id,String decision){
        organization.lock();var me=access.assertBusiness();var review=keywordReviews.findById(id).orElseThrow(()->new ApiException(404,"审核不存在"));
        if("canceled".equals(decision)){
            if(!review.applicantId.equals(me.getId()))throw new ApiException(403,"仅申请人可撤回");
            if(!"pending".equals(review.status))throw new ApiException(409,"审核已处理，请刷新");
            var original=task(review.taskId);
            review.status="canceled";review.decidedAt=java.time.Instant.now();keywordReviews.saveAndFlush(review);
            logEvent(review.taskId,"canceled",me.getId(),"撤回"+operationLabel(review.operation));
            Long currentReviewer=currentReviewerId(review);
            if(currentReviewer!=null) notifications.send(currentReviewer,"任务申请已撤回",original.getTitle(),"task-review",original.getId());
            return keywordReviews().stream().filter(r->r.id().equals(id)).findFirst().orElseThrow();
        }
        if(!Set.of("approved","rejected").contains(decision)) throw new ApiException(400,"无效审核结果");
        if(!me.getId().equals(currentReviewerId(review)) || review.applicantId.equals(me.getId()))throw new ApiException(403,"仅指定直属上级可审核，不能自审");
        var applicant=users.findById(review.applicantId).filter(access::isActiveBusiness).orElseThrow(()->new ApiException(409,"申请人已停用"));
        if(!validManager(me.getId(),me.getRole(),applicant))throw new ApiException(409,"直属上级已变化，不能继续审核");
        if(!"pending".equals(review.status))throw new ApiException(409,"审核已处理，请刷新");
        var task=task(review.taskId);
        requireLiveReview(task,review.payload);

        if("approved".equals(decision)){
            try{switch(review.operation){
                case "PROGRESS" -> {
                    if(!task.hasAssignee(review.applicantId) || !"approved".equals(task.getApprovalStatus())) throw new ApiException(409,"任务责任或审批状态已变化");
                    if(task.getVersion()!=review.baseVersion) throw new ApiException(409,"任务已变化，请撤回后重新提交进度");
                    applyProgress(task,json.readValue(review.payload,ProgressRequest.class),me.getId());
                }
                case "RESCHEDULE" -> {
                    assertCanReschedule(task,applicant.getId(),applicant.getRole());
                    if(task.getVersion()!=review.baseVersion) throw new ApiException(409,"任务已变化，请撤回后重新提交改期");
                    var change=json.readValue(review.payload,ScheduleChange.class);
                    assertSchedule(change.startAt(),change.dueAt());
                    applySchedule(task,change);
                }
                case "LABELS" -> {
                    if(!isParticipant(task,applicant.getId()) || !"approved".equals(task.getApprovalStatus()))
                        throw new ApiException(409,"任务责任或审批状态已变化");
                    if(task.getVersion()!=review.baseVersion)throw new ApiException(409,"任务已变化，请撤回后重新提交标签");
                    applyLabels(task,json.readValue(review.payload,LabelChange.class).labelIds());
                }
                case "KEYWORD_EDIT", "KEYWORD_DELETE" -> {participant(task,applicant);var input=json.readValue(review.payload,KeywordChange.class);if(input.remove()!=review.operation.equals("KEYWORD_DELETE"))throw new ApiException(400,"关键词操作不匹配");applyKeyword(task,input);}
                default -> throw new ApiException(400,"未知变更类型");
            }}catch(ApiException e){throw e;}catch(Exception e){throw new ApiException(400,"审核内容无效");}
        }
        tasks.saveAndFlush(task);review.reviewerId=me.getId();review.status=decision;review.decidedAt=java.time.Instant.now();keywordReviews.saveAndFlush(review);
        logEvent(task.getId(),review.operation.toLowerCase(java.util.Locale.ROOT)+"_"+decision,me.getId(),"审核"+decision);
        String result="approved".equals(decision)?"已批准":"已拒绝";
        notifications.send(review.applicantId,"任务审核"+result,operationLabel(review.operation)+"："+task.getTitle(),"task-review",task.getId());
        if("approved".equals(decision)){
            var recipients=participantIds(task);recipients.remove(review.applicantId);recipients.remove(me.getId());
            recipients.forEach(recipient->notifications.send(recipient,"任务已更新",operationLabel(review.operation)+"："+task.getTitle(),"task",task.getId()));
        }
        return keywordReviews().stream().filter(r->r.id().equals(id)).findFirst().orElseThrow();
    }
    private void softDelete(TaskEntity task,Long actorId) {
        task.softDelete(actorId);
        keywordReviews.findByTaskIdAndStatus(task.getId(),"pending").forEach(review->{
            review.status="canceled";review.decidedAt=Instant.now();keywordReviews.save(review);
            notifications.send(review.applicantId,"任务已删除，申请已取消",task.getTitle(),"task-review",task.getId());
        });
    }

}
