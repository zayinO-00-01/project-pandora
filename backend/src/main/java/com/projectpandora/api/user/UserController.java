package com.projectpandora.api.user;

import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.crm.CrmEmploymentProfiles;
import com.projectpandora.api.security.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {
    private final UserRepository users;
    private final AccessService access;
    private final PasswordEncoder passwords;
    private final OrganizationGuard organization;
    private final CrmEmploymentProfiles employmentProfiles;
    public UserController(UserRepository users,AccessService access,PasswordEncoder passwords,OrganizationGuard organization,
                          CrmEmploymentProfiles employmentProfiles) {
        this.users=users;this.access=access;this.passwords=passwords;this.organization=organization;
        this.employmentProfiles=employmentProfiles;
    }
    @GetMapping
    public List<UserSummary> list() {
        return access.downwardUsers().stream().sorted(Comparator.comparing(UserEntity::getId)).map(UserSummary::from).toList();
    }
    @GetMapping("/me")
    public ProfileResponse me() {
        var principal=access.currentUser();
        var user=users.findById(principal.getId())
            .orElseThrow(()->new ApiException(404,"用户不存在"));
        return profile(user);
    }
    private ProfileResponse profile(UserEntity user) {
        String managerName=user.getManagerId()==null ? null
            : users.findById(user.getManagerId()).map(UserEntity::getDisplayName).orElse(null);
        return ProfileResponse.from(user,managerName,employmentProfiles.forOwnProfile(user));
    }
    @PutMapping("/me")
    @Transactional
    public ProfileResponse updateOwnProfile(@Valid @RequestBody OwnProfileRequest request) {
        organization.lock();
        var principal=access.assertBusiness();
        var user=users.findById(principal.getId()).orElseThrow(()->new ApiException(404,"用户不存在"));
        // Older clients echo the display name; only the admin endpoint may write it.
        if(request.displayName()!=null && !Objects.equals(optionalText(request.displayName()),optionalText(user.getDisplayName())))
            throw new ApiException(403,"姓名由管理员维护，请刷新资料后再保存");
        // Legacy clients echo the current phone when editing other fields.
        if(request.phone()!=null && !Objects.equals(optionalText(request.phone()),optionalText(user.getPhone())))
            throw new ApiException(403,"手机号已变化，请刷新资料后再保存");
        if(request.newPhone()!=null) {
            String phone=ProfileRules.normalizePhone(request.newPhone());
            users.findByPhone(phone).filter(other->!other.getId().equals(user.getId()))
                .ifPresent(other->{throw new ApiException(400,"手机号已被使用");});
            user.setPhone(phone);
        }
        String emergencyPhone=ProfileRules.normalizeEmergencyPhone(request.emergencyPhone(),user.getEmergencyPhone());
        user.setEmergencyContact(ProfileRules.normalizeEmergencyContact(request.emergencyContact(),user.getEmergencyContact()));
        user.setEmergencyPhone(emergencyPhone);
        user.setAddress(optionalText(request.address()));
        users.saveAndFlush(user);
        return me();
    }
    private static String optionalText(String value) {
        return value==null || value.isBlank() ? null : value.trim();
    }
    public record OwnProfileRequest(@Size(max=64) String displayName,@Size(max=20) String phone,@Size(max=20) String newPhone,
        @Size(max=64) String emergencyContact,@Size(max=20) String emergencyPhone,@Size(max=255) String address) {}
    @PutMapping("/me/password")
    @Transactional
    public ChangePasswordResult changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        organization.lock();var principal=access.currentUser();
        var user=users.findById(principal.getId())
            .orElseThrow(()->new ApiException(404,"用户不存在"));
        if(!passwords.matches(request.currentPassword(),user.getPasswordHash()))
            throw new ApiException(400,"原密码不正确");
        if(request.currentPassword().equals(request.newPassword()))
            throw new ApiException(400,"新密码不能与原密码相同");
        user.setPasswordHash(passwords.encode(request.newPassword()));
        user.revokeSessions();
        users.save(user);
        return new ChangePasswordResult(true);
    }
    @PutMapping("/me/avatar")
    @Transactional
    public ProfileResponse updateAvatar(@Valid @RequestBody AvatarRequest request) {
        organization.lock();var principal=access.currentUser();
        var user=users.findById(principal.getId())
            .orElseThrow(()->new ApiException(404,"用户不存在"));
        String value=request.avatar().trim();
        if(value.startsWith("data:image/")) {
            if(!value.matches("^data:image/(png|jpe?g|webp);base64,[A-Za-z0-9+/=]+$"))
                throw new ApiException(400,"头像图片格式不支持");
            if(value.length()>200000)
                throw new ApiException(400,"头像图片过大，请重新选择");
            user.setAvatarImage(value);
            user.setAvatar(null);
        } else {
            if(value.codePointCount(0,value.length())>8)
                throw new ApiException(400,"头像名称过长");
            user.setAvatar(value);
            user.setAvatarImage(null);
        }
        users.saveAndFlush(user);
        return profile(user);
    }
    public record ChangePasswordRequest(@NotBlank String currentPassword,
        @NotBlank @Size(min=6,max=72) String newPassword) {}
    public record ChangePasswordResult(boolean ok) {}
    public record AvatarRequest(@NotBlank @Size(max=200000) String avatar) {}
    public record ProfileResponse(Long id,String username,String role,String displayName,Long managerId,String managerName,
        String avatar,String avatarImage,String phone,LocalDate birthDate,String gender,LocalDate hireDate,
        String emergencyContact,String emergencyPhone,String address,String departmentName,String jobTitle,String responsibilities) {
        static ProfileResponse from(UserEntity u,String managerName,CrmEmploymentProfiles.EmploymentDetails employment) {
            return new ProfileResponse(u.getId(),u.getUsername(),u.getRole().name(),u.getDisplayName(),u.getManagerId(),managerName,
                u.getAvatar(),u.getAvatarImage(),u.getPhone(),u.getBirthDate(),u.getGender(),u.getHireDate(),
                u.getEmergencyContact(),u.getEmergencyPhone(),u.getAddress(),employment.departmentName(),employment.jobTitle(),employment.responsibilities());
        }
    }
    public record Organization(List<UserSummary> members,UserSummary manager,List<UserSummary> assignees) {}
    @GetMapping("/organization")
    public Organization organization() {
        var me=access.assertBusiness();
        var manager=me.getManagerId()==null ? null : users.findById(me.getManagerId()).filter(access::isDirectManager).map(UserSummary::from).orElse(null);
        var members=access.downwardUsers().stream().filter(u->!u.getId().equals(me.getId()))
            .sorted(Comparator.comparingInt((UserEntity u)->AccessService.rank(u.getRole())).reversed().thenComparing(UserEntity::getId))
            .map(UserSummary::from).toList();
        var assignees=access.dispatchAssignees().stream()
            .sorted(Comparator.comparingInt((UserEntity u)->AccessService.rank(u.getRole())).reversed().thenComparing(UserEntity::getId))
            .map(UserSummary::from).toList();
        return new Organization(members,manager,assignees);
    }
}
