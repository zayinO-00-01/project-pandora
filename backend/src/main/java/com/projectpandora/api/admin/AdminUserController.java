package com.projectpandora.api.admin;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.crm.CrmAccountLifecycle;
import com.projectpandora.api.crm.CrmContracts;
import org.springframework.web.multipart.MultipartFile;
import com.projectpandora.api.security.AccessService;
import com.projectpandora.api.user.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private static final String ADMIN_TITLE="管理员";
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AccessService access;
    private final OrganizationGuard organization;
    private final ViewRequestRepository requests;
    private final CrmContracts contracts;
    private final CrmAccountLifecycle crmAccounts;
    public AdminUserController(UserRepository users,PasswordEncoder passwords,AccessService access,
            OrganizationGuard organization,ViewRequestRepository requests,CrmAccountLifecycle crmAccounts, CrmContracts contracts) {
        this.contracts=contracts;
        this.users=users;this.passwords=passwords;this.access=access;this.organization=organization;this.requests=requests;
        this.crmAccounts=crmAccounts;
    }
    @GetMapping
    public List<AdminUserResponse> list() {
        access.assertAdmin();return users.findAll().stream().sorted(Comparator.comparing(UserEntity::getId)).map(AdminUserResponse::from).toList();
    }
    @PostMapping
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ResponseEntity<AdminUserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        access.assertAdmin();organization.lock();access.assertAdmin();
        // Re-read after waiting for the lock so concurrent inserts are included in uniqueness checks.
        var currentUsers=users.findAll();
        String username=request.username().trim();
        if(!username.matches("[A-Za-z0-9_]{3,64}")) throw new ApiException(400,"账号须为3至64位字母、数字或下划线");
        if(currentUsers.stream().anyMatch(user->username.equalsIgnoreCase(user.getUsername()))) throw new ApiException(400,"账号已存在");
        String phone=ProfileRules.normalizePhone(request.phone());
        if(users.findByPhone(phone).isPresent()) throw new ApiException(400,"手机号已被使用");
        String idCard=ProfileRules.normalizeIdCard(request.idCard());
        if(users.findByIdCard(idCard).isPresent()) throw new ApiException(400,"身份证号已被使用");
        assertRequiredManager(request.role(),request.managerId());
        assertAssignableManager(request.managerId());
        UserEntity user=new UserEntity();user.setUsername(username);user.setPasswordHash(passwords.encode(request.password()));
        user.setRole(request.role());user.setDisplayName(request.role()==Role.ADMIN ? ADMIN_TITLE : availableName(request.displayName(),currentUsers,null));
        user.setManagerId(request.managerId());user.setDisabled(Boolean.TRUE.equals(request.disabled()));user.setCreatedAt(Instant.now());
        if(request.role()==Role.DEPT_HEAD)user.setDepartmentName(trimToNull(request.departmentName()));
        applyProfile(user,phone,idCard,ProfileRules.birthDateFromId(idCard),request.gender(),request.hireDate(),
            request.emergencyContact(),request.emergencyPhone(),request.address());
        var all=new ArrayList<>(currentUsers);all.add(user);validateHierarchy(all);
        return ResponseEntity.status(201).body(AdminUserResponse.from(users.saveAndFlush(user)));
    }
    @PostMapping(value="/onboard", consumes="multipart/form-data")
    @Transactional(isolation=Isolation.READ_COMMITTED, rollbackFor=Exception.class)
    public ResponseEntity<AdminUserResponse> onboard(@Valid @RequestPart("account") CreateUserRequest account,
            @RequestPart("file") MultipartFile file, @RequestParam String title, @RequestParam LocalDate signedOn,
            @RequestParam LocalDate startOn, @RequestParam LocalDate endOn) throws java.io.IOException {
        access.assertAdmin();
        if (account.role()==Role.ADMIN) throw new ApiException(400,"管理员不能绑定劳动合同");
        var created=create(account);
        contracts.onboard(access.currentUser().getId(),created.getBody().id(),title,signedOn,startOn,endOn,file);
        return created;
    }
    @PostMapping("/{id}/offboard")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminUserResponse offboard(@PathVariable Long id) {
        access.assertAdmin();
        organization.lock();
        access.assertAdmin();
        var user=users.findById(id).orElseThrow(()->new ApiException(404,"用户不存在"));
        if (user.getRole()==Role.ADMIN) throw new ApiException(400,"管理员不属于员工档案");
        if (user.getLeftOn()!=null) throw new ApiException(409,"已办理离职");
        if (users.findAll().stream().anyMatch(u -> !u.isDisabled() && id.equals(u.getManagerId())))
            throw new ApiException(409,"请先为在职下属调整直属上级");
        LocalDate today=LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        if (user.getHireDate()!=null && user.getHireDate().isAfter(today)) throw new ApiException(409,"离职日期不能早于入职日期");
        var change=new UpdateUserRequest();
        change.disabled=true;
        update(id,change);
        user.setLeftOn(today);
        return AdminUserResponse.from(users.saveAndFlush(user));
    }
    @PatchMapping("/{id}")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminUserResponse update(@PathVariable Long id,@Valid @RequestBody UpdateUserRequest request) {
        access.assertAdmin();organization.lock();access.assertAdmin();
        // Re-read after waiting for the lock so concurrent inserts are included in uniqueness checks.
        var currentUsers=users.findAll();
        var user=users.findById(id).orElseThrow(()->new ApiException(404,"用户不存在"));
        if(user.getLeftOn()!=null) throw new ApiException(409,"已离职，档案仅供查阅");
        Role oldRole=user.getRole();Long oldManager=user.getManagerId();boolean oldDisabled=user.isDisabled();
        boolean disabling=!oldDisabled && Boolean.TRUE.equals(request.disabled);
        boolean leavingBusiness=oldRole!=Role.ADMIN && request.role==Role.ADMIN;
        if(disabling || leavingBusiness) {
            crmAccounts.accountUnavailable(access.currentUser().getId(),id,disabling);
        } else if(oldRole==Role.FOUNDER && request.role!=null && request.role!=Role.FOUNDER) {
            crmAccounts.founderDemoted(access.currentUser().getId(),id);
        }
        if(request.role!=null) user.setRole(request.role);
        if(user.getRole()==Role.ADMIN) user.setDisplayName(ADMIN_TITLE);
        else if(request.displayName!=null || oldRole==Role.ADMIN) user.setDisplayName(availableName(request.displayName,currentUsers,id));
        if(user.getRole()!=Role.DEPT_HEAD)user.setDepartmentName(null);
        else if(request.departmentName!=null)user.setDepartmentName(trimToNull(request.departmentName));
        if(request.managerId!=null || Boolean.TRUE.equals(request.clearManager)) {
            Long manager=Boolean.TRUE.equals(request.clearManager) ? null : request.managerId;
            user.setManagerId(manager);
        }
        if(user.getRole()!=oldRole || request.managerId!=null || Boolean.TRUE.equals(request.clearManager)) {
            assertRequiredManager(user.getRole(),user.getManagerId());
            assertAssignableManager(user.getManagerId());
        }
        if(request.disabled!=null) user.setDisabled(request.disabled);
        boolean passwordChanged=request.password!=null && !request.password.isBlank();
        if(passwordChanged) user.setPasswordHash(passwords.encode(request.password));
        if(passwordChanged || oldDisabled!=user.isDisabled()) user.revokeSessions();
        applyProfileUpdate(user,request);
        validateHierarchy(currentUsers);
        if(oldRole!=user.getRole() || !Objects.equals(oldManager,user.getManagerId()) || oldDisabled!=user.isDisabled()) {
            for(var r:requests.findByRequesterIdOrTargetIdOrderByUpdatedAtDesc(id,id)) {
                if("pending".equals(r.status) || "approved".equals(r.status)) {
                    r.status="revoked";r.updatedAt=Instant.now();requests.save(r);
                }
            }
        }
        return AdminUserResponse.from(users.saveAndFlush(user));
    }
    private static String availableName(String name,List<UserEntity> all,Long id) {
        String value=trimToNull(name);
        if(value==null) throw new ApiException(400,"姓名不能为空");
        if(!value.matches("[\\p{IsHan}A-Za-z]+(?: [\\p{IsHan}A-Za-z]+)*")) throw new ApiException(400,"姓名只能填写中文或英文字母");
        if(all.stream().anyMatch(user->!Objects.equals(user.getId(),id) && value.equalsIgnoreCase(trimToNull(user.getDisplayName()))))
            throw new ApiException(400,"姓名已被使用");
        return value;
    }
    private static void assertRequiredManager(Role role,Long managerId) {
        if(role!=Role.ADMIN && role!=Role.FOUNDER && managerId==null) throw new ApiException(400,"请选择直属上级");
    }
    private void assertAssignableManager(Long id) {
        if(id==null) return;
        var manager=users.findById(id).orElseThrow(()->new ApiException(400,"上级用户不存在"));
        if(manager.isDisabled() || !AccessService.isLeader(manager.getRole())) throw new ApiException(400,"上级必须是启用的业务领导");
    }
    private void validateHierarchy(List<UserEntity> all) {
        Map<Long,UserEntity> byId=new HashMap<>();all.forEach(u->{if(u.getId()!=null) byId.put(u.getId(),u);});
        for(var user:all) {
            Long managerId=user.getManagerId();
            if(managerId==null) continue;
            var manager=byId.get(managerId);
            if(user.getRole()==Role.ADMIN || user.getRole()==Role.FOUNDER || manager==null
                || !AccessService.isLeader(manager.getRole()) || AccessService.rank(manager.getRole())<=AccessService.rank(user.getRole()))
                throw new ApiException(400,"角色与上下级层级不匹配");
            Set<Long> seen=new HashSet<>();if(user.getId()!=null) seen.add(user.getId());
            Long current=managerId;
            while(current!=null) {
                if(!seen.add(current)) throw new ApiException(400,"上下级不能形成循环");
                var ancestor=byId.get(current);current=ancestor==null ? null : ancestor.getManagerId();
            }
        }
    }
    private void applyProfile(UserEntity user,String phone,String idCard,LocalDate birthDate,String gender,
            LocalDate hireDate,String emergencyContact,String emergencyPhone,String address) {
        user.setPhone(phone);
        user.setIdCard(idCard);
        user.setBirthDate(ProfileRules.validateBirthDate(birthDate));
        user.setGender(ProfileRules.normalizeGender(gender));
        user.setHireDate(hireDate);
        user.setEmergencyContact(ProfileRules.normalizeEmergencyContact(emergencyContact,null));
        user.setEmergencyPhone(ProfileRules.normalizeEmergencyPhone(emergencyPhone,null));
        user.setAddress(trimToNull(address));
    }
    private void applyProfileUpdate(UserEntity user,UpdateUserRequest r) {
        if(r.phone!=null) {
            String phone=ProfileRules.normalizePhone(r.phone);
            users.findByPhone(phone).filter(other->!other.getId().equals(user.getId()))
                .ifPresent(other->{throw new ApiException(400,"手机号已被使用");});
            user.setPhone(phone);
        }
        if(r.idCard!=null) {
            String idCard=ProfileRules.normalizeIdCard(r.idCard);
            users.findByIdCard(idCard).filter(other->!other.getId().equals(user.getId()))
                .ifPresent(other->{throw new ApiException(400,"身份证号已被使用");});
            user.setIdCard(idCard);
            user.setBirthDate(ProfileRules.birthDateFromId(idCard));
        } else if(r.birthDatePresent && user.getIdCard()==null) {
            user.setBirthDate(ProfileRules.validateBirthDate(r.birthDate));
        }
        if(r.gender!=null) user.setGender(ProfileRules.normalizeGender(r.gender));
        if(r.hireDatePresent) user.setHireDate(r.hireDate);
        if(r.emergencyContact!=null) user.setEmergencyContact(ProfileRules.normalizeEmergencyContact(r.emergencyContact,user.getEmergencyContact()));
        if(r.emergencyPhone!=null) user.setEmergencyPhone(ProfileRules.normalizeEmergencyPhone(r.emergencyPhone,user.getEmergencyPhone()));
        if(r.address!=null) user.setAddress(trimToNull(r.address));
    }
    private static String trimToNull(String value) {
        if(value==null) return null;String trimmed=value.trim();return trimmed.isEmpty() ? null : trimmed;
    }
    public record CreateUserRequest(@NotBlank @Size(min=3,max=64) String username,
        @NotBlank @Size(min=6,max=72) String password,@NotNull Role role,@Size(max=64) String displayName,Long managerId,Boolean disabled,
        String phone,String idCard,LocalDate birthDate,String gender,LocalDate hireDate,
        @Size(max=64) String emergencyContact,@Size(max=20) String emergencyPhone,@Size(max=255) String address,
        @Size(max=64) String departmentName) {}
    public static class UpdateUserRequest {
        public Role role;
        @JsonSetter(nulls=Nulls.FAIL) @Size(max=64) public String displayName;
        @JsonSetter(nulls=Nulls.FAIL) public Long managerId;
        public Boolean clearManager,disabled;
        @Size(min=6,max=72) public String password;
        @JsonSetter(nulls=Nulls.FAIL) @Size(max=20) public String phone;
        @JsonSetter(nulls=Nulls.FAIL) @Size(max=20) public String idCard;
        @Size(max=20) public String emergencyPhone;
        public String gender;
        @Size(max=64) public String emergencyContact,departmentName;
        @Size(max=255) public String address;
        private LocalDate birthDate,hireDate;
        private boolean birthDatePresent,hireDatePresent;

        @JsonSetter("birthDate")
        public void setBirthDate(LocalDate value) {birthDate=value;birthDatePresent=true;}

        @JsonSetter("hireDate")
        public void setHireDate(LocalDate value) {hireDate=value;hireDatePresent=true;}
    }
    public record AdminUserResponse(Long id,String username,String role,String displayName,Long managerId,boolean disabled,
        String phone,String idCard,LocalDate birthDate,String gender,LocalDate hireDate,
        String emergencyContact,String emergencyPhone,String address,String departmentName,LocalDate leftOn) {
        static AdminUserResponse from(UserEntity u) {
            return new AdminUserResponse(u.getId(),u.getUsername(),u.getRole().name(),u.getDisplayName(),u.getManagerId(),u.isDisabled(),
                u.getPhone(),u.getIdCard(),u.getBirthDate(),u.getGender(),u.getHireDate(),
                u.getEmergencyContact(),u.getEmergencyPhone(),u.getAddress(),u.getDepartmentName(),u.getLeftOn());
        }
    }
}
