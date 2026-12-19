package com.projectpandora.api.task;

import com.projectpandora.api.user.UserEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "dispatch_tasks")
@org.hibernate.annotations.SQLRestriction("reception_example = false")
public class TaskEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 128)
    private String title;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String detail;
    @Column(nullable = false, length = 16)
    private String priority;
    @Column(name = "due_at")
    private Instant dueAt;
    @Column(name = "start_at")
    private Instant startAt;
    @Column(nullable = false, length = 16)
    private String status = "todo";
    private Integer progress;
    @Column(name = "progress_note", nullable = false, columnDefinition = "TEXT")
    private String progressNote = "";
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false, updatable = false)
    private UserEntity creator;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignee_id", nullable = false, updatable = false)
    private UserEntity assignee;
    @ManyToMany
    @JoinTable(name = "task_assignees", joinColumns = @JoinColumn(name = "task_id"),
        inverseJoinColumns = @JoinColumn(name = "user_id"))
    @org.hibernate.annotations.BatchSize(size = 50)
    private Set<UserEntity> assignees = new LinkedHashSet<>();
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "approval_status", nullable = false, length = 16)
    private String approvalStatus = "approved";
    @Column(name = "approval_note", nullable = false, length = 500)
    private String approvalNote = "";
    @Column(name = "reviewer_id")
    private Long reviewerId;
    @Column(name = "reviewed_at")
    private Instant reviewedAt;
    @Column(name = "review_status", nullable = false, length = 24)
    private String reviewStatus = "none";
    @Column(name = "review_reason", columnDefinition = "TEXT")
    private String reviewReason;
    @Column(name = "reviewed_by")
    private Long reviewedBy;
    @Column(name = "lifecycle_reviewed_at")
    private Instant lifecycleReviewedAt;
    @Column(name = "pending_change", columnDefinition = "TEXT")
    private String pendingChange;
    @Column(name = "deleted_at")
    private Instant deletedAt;
    @Column(name = "deleted_by")
    private Long deletedBy;

    @ManyToOne(fetch=FetchType.EAGER) @JoinColumn(name="label_id")
    private com.projectpandora.api.label.WorkLabel label;
    @jakarta.persistence.Version private long version;
    public com.projectpandora.api.label.WorkLabel getLabel(){return label;}
    void setLabel(com.projectpandora.api.label.WorkLabel value){label=value;}
    public long getVersion(){return version;}
    @jakarta.persistence.OneToMany(fetch=FetchType.EAGER)
    @JoinColumn(name="task_id",insertable=false,updatable=false)
    @jakarta.persistence.OrderBy("id ASC")
    private java.util.List<TaskKeyword> keywords=new java.util.ArrayList<>();
    public java.util.List<TaskKeyword> getKeywords(){return keywords;}
    void touch(){updatedAt=Instant.now();}
    protected TaskEntity() {}

    TaskEntity(CreateTaskRequest request, UserEntity creator, List<UserEntity> assignees) {
        title = request.title(); detail = request.detail(); priority = request.priority();
        dueAt = request.dueAt(); startAt = request.startAt(); this.creator = creator;
        this.assignee = assignees.get(0);
        this.assignees.addAll(assignees);
    }

    @PrePersist
    void onCreate() { createdAt = Instant.now(); updatedAt = createdAt; }
    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }
    void updateProgress(String state, Integer value, String note) { status = state; progress = value; progressNote = note; }
    void applyDefinition(String title, String detail, String priority, Instant dueAt, Instant startAt) {
        this.title = title; this.detail = detail; this.priority = priority; this.dueAt = dueAt; this.startAt = startAt;
    }
    void softDelete(Long actor) { this.deletedAt = Instant.now(); this.deletedBy = actor; }
    boolean isDeleted() { return deletedAt != null; }

    void requireApproval() { approvalStatus="pending";approvalNote="";reviewerId=null;reviewedAt=null; }
    void withdrawApproval() { approvalStatus="rejected";approvalNote="申请已撤回"; }
    void review(String decision, String note, Long reviewer) {
        approvalStatus = decision; approvalNote = note; reviewerId = reviewer; reviewedAt = Instant.now();
    }
    public String getApprovalStatus() { return approvalStatus; }
    public String getApprovalNote() { return approvalNote; }
    public Long getReviewerId() { return reviewerId; }
    public Instant getReviewedAt() { return reviewedAt; }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getDetail() { return detail; }
    public String getPriority() { return priority; }
    public Instant getStartAt() { return startAt; }
    public Instant getDueAt() { return dueAt; }
    public String getStatus() { return status; }
    public Integer getProgress() { return progress; }
    public String getProgressNote() { return progressNote; }
    public UserEntity getCreator() { return creator; }
    public UserEntity getAssignee() { return assignee; }
    List<UserEntity> getAssignees() {
        // Keep the primary first, including rows written by older versions.
        var result = new java.util.ArrayList<UserEntity>();
        result.add(assignee);
        assignees.stream().filter(user -> !assignee.getId().equals(user.getId()))
            .sorted(java.util.Comparator.comparing(UserEntity::getId)).forEach(result::add);
        return result;
    }
    boolean hasAssignee(Long id) {
        return assignee.getId().equals(id) || assignees.stream().anyMatch(user -> user.getId().equals(id));
    }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }
    public String getReviewReason() { return reviewReason; }
    public void setReviewReason(String reviewReason) { this.reviewReason = reviewReason; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public Instant getLifecycleReviewedAt() { return lifecycleReviewedAt; }
    public void setLifecycleReviewedAt(Instant lifecycleReviewedAt) { this.lifecycleReviewedAt = lifecycleReviewedAt; }
    public String getPendingChange() { return pendingChange; }
    public void setPendingChange(String pendingChange) { this.pendingChange = pendingChange; }
    public Instant getDeletedAt() { return deletedAt; }
    public Long getDeletedBy() { return deletedBy; }
}
