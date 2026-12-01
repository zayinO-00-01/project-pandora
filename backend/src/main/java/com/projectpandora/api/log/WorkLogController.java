package com.projectpandora.api.log;

import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.security.AccessService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/logs")
public class WorkLogController {
    private final com.projectpandora.api.user.OrganizationGuard guard;
    private final WorkLogRepository logs;
    private final com.projectpandora.api.label.ContentLabelStore contentLabels;
    private final com.projectpandora.api.user.UserRepository users;
    private final AccessService access;
    private final com.projectpandora.api.label.LabelService labels;
    public WorkLogController(WorkLogRepository logs,AccessService access,com.projectpandora.api.label.LabelService labels,com.projectpandora.api.user.UserRepository users,com.projectpandora.api.label.ContentLabelStore contentLabels,com.projectpandora.api.user.OrganizationGuard guard) {this.guard=guard;this.contentLabels=contentLabels;this.logs=logs;this.access=access;this.labels=labels;this.users=users;}
    @GetMapping("/integrity")
    public IntegrityResponse integrity() {
        return new IntegrityResponse(true, "完整性校验通过: user="+access.assertBusiness().getUsername(),false);
    }
    @GetMapping
    public List<WorkLogResponse> list(@RequestParam(required=false) LocalDate date,
                                     @RequestParam(required=false) Long userId) {
        Long me=access.assertBusiness().getId();
        Long target=userId==null ? me : userId;
        access.assertCanViewUserLogs(target);
        var result=date==null ? logs.findByUserIdOrderByCreatedAtDesc(target) : logs.coveringDate(target,date);
        return result.stream().filter(e->me.equals(target) || "submitted".equals(e.getStatus())).map(WorkLogResponse::from).toList();
    }
    @PostMapping
    @Transactional
    public ResponseEntity<WorkLogResponse> create(@Valid @RequestBody CreateLogRequest r) {
        guard.lock();
        assertCreatable(r.logDate());
        var end=r.endDate()==null ? r.logDate() : r.endDate();
        if(!end.equals(r.logDate()))throw new ApiException(400,"日报只能选择一天，暂不支持连续多日记录");
        Long userId=access.assertBusiness().getId();
        users.lockById(userId).orElseThrow(()->new ApiException(401,"账号不可用"));
        // Use a current read after serializing by owner, including on MySQL repeatable read.
        if(!logs.lockCoveringDate(userId,r.logDate()).isEmpty())throw new ApiException(409,"这一天已有日志，请打开原日志查看或修改");
        var e=new WorkLogEntity();
        e.setUserId(userId); e.setLogDate(r.logDate()); e.setEndDate(end);
        e.setLabel(labels.resolve(r.labelId(),null)); e.setContent(r.content().trim()); e.setStatus(r.status()==null ? "submitted" : r.status());
        logs.saveAndFlush(e);contentLabels.save("log",e.getId(),r.labelIds());
        return ResponseEntity.status(201).body(WorkLogResponse.from(e));
    }
    @PutMapping("/{id}")
    @Transactional
    public WorkLogResponse update(@PathVariable Long id, @Valid @RequestBody CreateLogRequest r) {
        guard.lock();
        var e=authorLog(id);
        assertModifiable(e);
        if(r.baseRevision()!=null && r.baseRevision()!=e.getRevision())
            throw new ApiException(409,"日志已在其他设备更新，本机内容仍保留。请先查看最新版本再决定如何合并。");
        var end=r.endDate()==null ? e.getEndDate() : r.endDate();
        if(!e.getLogDate().equals(r.logDate()) || !e.getEndDate().equals(end))
            throw new ApiException(400,"已创建日志的日期范围不能修改");
        if("submitted".equals(e.getStatus()) && "draft".equals(r.status()))
            throw new ApiException(400,"已提交日志不能改回草稿");
        e.setLogDate(r.logDate()); e.setEndDate(end); e.setContent(r.content().trim());
        e.setLabel(labels.resolve(r.labelId(),e.getLabel()));
        if(r.status()!=null) e.setStatus(r.status());
        contentLabels.save("log",e.getId(),r.labelIds());
        return WorkLogResponse.from(logs.saveAndFlush(e));
    }
    @PostMapping("/{id}/submit")
    @Transactional
    public WorkLogResponse submit(@PathVariable Long id) {
        guard.lock();
        var e=authorLog(id); assertModifiable(e); e.setStatus("submitted");
        return WorkLogResponse.from(logs.saveAndFlush(e));
    }
    private WorkLogEntity authorLog(Long id) {
        Long owner=access.assertBusiness().getId();
        users.lockById(owner).orElseThrow(()->new ApiException(401,"账号不可用"));
        return logs.lockByOwnerAndId(owner,id).orElseThrow(() -> logs.existsById(id)
            ? new ApiException(403,"只能修改或提交自己的日志") : new ApiException(404,"日志不存在"));
    }
    private void assertCreatable(LocalDate date) {
        var today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        if(date.isBefore(today.minusDays(2)) || date.isAfter(today))
            throw new ApiException(400,"仅可创建今天、昨天和前天的日报");
    }
    private void assertModifiable(WorkLogEntity log) {
        var now=java.time.Instant.now();
        var created=log.getCreatedAt();
        if(created==null || now.isBefore(created) || !now.isBefore(created.plus(java.time.Duration.ofHours(24))))
            throw new ApiException(403,"日志创建后24小时内可修改或提交，超过时限后仅可查看");
    }
}
