package com.projectpandora.api.business;
import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.security.AccessService;
import com.projectpandora.api.user.DirectoryController;
import com.projectpandora.api.user.OrganizationGuard;
import com.projectpandora.api.user.UserEntity;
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
 private final DirectoryController directory; private final OrganizationGuard organization;
 public BusinessController(BusinessRepository records,AccessService access,UserRepository users,DirectoryController directory,OrganizationGuard organization){
  this.records=records;this.access=access;this.users=users;this.directory=directory;this.organization=organization;
 }
 public record Input(@NotBlank @Size(max=80) String requestId,@NotBlank @Pattern(regexp="customer|service|activity") String kind,
  @NotBlank @Size(max=80) String title,@Size(max=200) String subtitle,@Size(max=5000) String detail,LocalDate activityDate,
  @Size(max=30) Set<@NotNull @Positive Long> participantIds) {
  public Input(String requestId,String kind,String title,String subtitle,String detail,LocalDate activityDate){
   this(requestId,kind,title,subtitle,detail,activityDate,Set.of());
  }
 }
 public record Confirmation(@NotNull @PositiveOrZero Long baseRevision) {}
 @GetMapping @Transactional(readOnly=true) public List<BusinessRecord> list(@RequestParam(defaultValue="false") boolean mine){
  var viewer=access.assertBusiness().getId();
  var owners=mine?List.of(viewer):access.downwardUsers().stream().map(UserEntity::getId).toList();
  var result=records.findVisible(owners,viewer,mine);
  addActivityPeople(result);
  return result;
 }
 @PostMapping @Transactional public ResponseEntity<BusinessRecord> create(@Valid @RequestBody Input input){
  var owner=access.assertBusiness().getId();
  var people=input.participantIds()==null?Set.<Long>of():input.participantIds();
  if(!people.isEmpty() && !"activity".equals(input.kind()))throw new ApiException(400,"仅独立活动可登记参与人");
  if(people.isEmpty())users.lockById(owner).orElseThrow(()->new ApiException(401,"账号不可用"));
  else {organization.lock();access.assertBusiness();}
  if(input.title().isBlank())throw new ApiException(400,"名称不能为空");
  if("activity".equals(input.kind()) && input.activityDate()==null)throw new ApiException(400,"请选择活动日期");
  var previous=records.findByOwnerIdAndRequestId(owner,input.requestId());
  if(previous.isPresent()){
   var e=previous.get();
   if(!e.title.equals(input.title().trim()) || !e.kind.equals(input.kind()) || !e.subtitle.equals(clean(input.subtitle())) || !e.detail.equals(clean(input.detail())) || !Objects.equals(e.activityDate,input.activityDate()) || !e.participantIds.equals(people))throw new ApiException(409,"此提交标识已用于其他内容");
   addActivityPeople(List.of(e));
   return ResponseEntity.ok(e);
  }
  if(!people.isEmpty()){
   var candidates=new HashSet<Long>();
   directory.list().forEach(person->candidates.add(person.id()));
   if(!candidates.containsAll(people))throw new ApiException(400,"请选择通讯录中的在职参与人");
  }
  var e=new BusinessRecord();e.ownerId=owner;e.requestId=input.requestId();e.kind=input.kind();e.title=input.title().trim();e.subtitle=clean(input.subtitle());e.detail=clean(input.detail());e.activityDate=input.activityDate();
  e.participantIds.addAll(people);
  var saved=records.saveAndFlush(e);
  addActivityPeople(List.of(saved));
  return ResponseEntity.status(201).body(saved);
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
 private void addActivityPeople(List<BusinessRecord> records){
  var activities=records.stream().filter(e->"activity".equals(e.kind)).toList();
  if(activities.isEmpty())return;
  Set<Long> ids=new HashSet<>();
  activities.forEach(e->{ids.add(e.ownerId);ids.addAll(e.participantIds);});
  Map<Long,String> names=new HashMap<>();
  users.findAllById(ids).forEach(u->names.put(u.getId(),
      u.getDisplayName()==null || u.getDisplayName().isBlank()?u.getUsername():u.getDisplayName()));
  activities.forEach(e->{
   e.ownerName=names.get(e.ownerId);
   e.participants=e.participantIds.stream().sorted()
       .map(id->new BusinessRecord.Participant(id,names.get(id))).toList();
  });
 }
 private static String clean(String s){return s==null?"":s.trim();}
}
