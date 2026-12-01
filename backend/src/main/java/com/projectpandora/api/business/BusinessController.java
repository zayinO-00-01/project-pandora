package com.projectpandora.api.business;
import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.security.AccessService;
import com.projectpandora.api.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/business")
public class BusinessController {
 private final BusinessRepository records; private final AccessService access; private final UserRepository users;
 public BusinessController(BusinessRepository records,AccessService access,UserRepository users){this.records=records;this.access=access;this.users=users;}
 public record Input(@NotBlank @Size(max=80) String requestId,@NotBlank @Pattern(regexp="customer|service|activity") String kind,
  @NotBlank @Size(max=80) String title,@Size(max=200) String subtitle,@Size(max=5000) String detail,LocalDate activityDate) {}
 public record Confirmation(@NotNull @PositiveOrZero Long baseRevision) {}
 @GetMapping public List<BusinessRecord> list(){return records.findByOwnerIdInOrderByCreatedAtDesc(access.downwardUsers().stream().map(u->u.getId()).toList());}
 @PostMapping @Transactional public ResponseEntity<BusinessRecord> create(@Valid @RequestBody Input input){
  var owner=access.assertBusiness().getId();
  users.lockById(owner).orElseThrow(()->new ApiException(401,"账号不可用"));
  if(input.title().isBlank())throw new ApiException(400,"名称不能为空");
  if("activity".equals(input.kind()) && input.activityDate()==null)throw new ApiException(400,"请选择活动日期");
  var previous=records.findByOwnerIdAndRequestId(owner,input.requestId());
  if(previous.isPresent()){
   var e=previous.get();
   if(!e.title.equals(input.title().trim()) || !e.kind.equals(input.kind()) || !e.subtitle.equals(clean(input.subtitle())) || !e.detail.equals(clean(input.detail())) || !Objects.equals(e.activityDate,input.activityDate()))throw new ApiException(409,"此提交标识已用于其他内容");
   return ResponseEntity.ok(e);
  }
  var e=new BusinessRecord();e.ownerId=owner;e.requestId=input.requestId();e.kind=input.kind();e.title=input.title().trim();e.subtitle=clean(input.subtitle());e.detail=clean(input.detail());e.activityDate=input.activityDate();
  return ResponseEntity.status(201).body(records.saveAndFlush(e));
 }
 @PostMapping("/{id}/confirm") @Transactional public BusinessRecord confirm(@PathVariable Long id,@Valid @RequestBody Confirmation input){
  var me=access.assertBusiness();
  var e=records.findById(id).orElseThrow(()->new ApiException(404,"业务记录不存在"));
  if(access.downwardUsers().stream().noneMatch(u->u.getId().equals(e.ownerId)))throw new ApiException(403,"无权操作该业务记录");
  if(!"service".equals(e.kind))throw new ApiException(400,"仅服务记录可确认");
  if(e.revision!=input.baseRevision())throw new ApiException(409,"记录已变化，请刷新后重试");
  if(!"confirmed".equals(e.status)){e.status="confirmed";e.confirmedAt=Instant.now();e.confirmedBy=me.getId();}
  return records.saveAndFlush(e);
 }
 private static String clean(String s){return s==null?"":s.trim();}
}
