package com.projectpandora.api.crm;

import com.projectpandora.api.user.Role;
import com.projectpandora.api.user.UserEntity;
import com.projectpandora.api.user.UserRepository;
import java.util.HashSet;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
public class CrmEmploymentProfiles {
    private final CrmStore db;
    private final UserRepository users;

    CrmEmploymentProfiles(CrmStore db, UserRepository users) {
        this.db = db;
        this.users = users;
    }

    private record Duties(String jobTitle, String responsibilities) {}
    public record EmploymentDetails(String departmentName, String jobTitle, String responsibilities) {}

    public EmploymentDetails forOwnProfile(UserEntity user) {
        if (user.getRole() == Role.ADMIN) return new EmploymentDetails(null, null, null);
        var duties = db.one(Duties.class, "SELECT job_title,responsibilities FROM crm_staff_profiles WHERE user_id=?", user.getId())
            .orElse(new Duties(null, null));
        return new EmploymentDetails(department(user, id -> users.findById(id).orElse(null)), duties.jobTitle(), duties.responsibilities());
    }

    static String department(UserEntity user, Function<Long, UserEntity> memberById) {
        var seen = new HashSet<Long>();
        var member = user;
        while (member != null && member.getRole() != Role.ADMIN && seen.add(member.getId())) {
            if (member.getRole() == Role.DEPT_HEAD) {
                var name = member.getDepartmentName();
                return name == null || name.isBlank() ? "未命名部门 #" + member.getId() : name.strip();
            }
            Long managerId = member.getManagerId();
            member = managerId == null ? null : memberById.apply(managerId);
        }
        return user.getRole() == Role.FOUNDER ? "公司管理" : "未分配部门";
    }
}
