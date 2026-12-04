package com.projectpandora.api.user;

import java.util.*;
import org.springframework.boot.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component @Order(2)
public class DirectManagerRepair implements ApplicationRunner {
    private final OrganizationGuard guard;
    public DirectManagerRepair(OrganizationGuard guard){this.guard=guard;}
    @Override @Transactional public void run(ApplicationArguments args){
        if (args != null && args.containsOption("seed-phase2-demo")) return;
        repair(guard.lock());
    }
    static void repair(List<UserEntity> users) {
        var byId=new HashMap<Long,UserEntity>();users.forEach(u->byId.put(u.getId(),u));
        var founders=users.stream().filter(u->u.getRole()==Role.FOUNDER && !u.isDisabled()).toList();
        var departments=users.stream().filter(u->u.getRole()==Role.DEPT_HEAD && !u.isDisabled()).toList();
        for(var user:users) {
            if(user.getRole()==Role.FOUNDER)user.setManagerId(null);
            if(user.getRole()==Role.DEPT_HEAD && founders.size()==1)user.setManagerId(founders.get(0).getId());
            if(user.getRole()!=Role.TEAM_LEAD)continue;
            var seen=new HashSet<Long>();var parent=byId.get(user.getManagerId());
            while(parent!=null && seen.add(parent.getId()) && parent.getRole()!=Role.DEPT_HEAD)parent=byId.get(parent.getManagerId());
            if(parent!=null && parent.getRole()==Role.DEPT_HEAD && !parent.isDisabled())user.setManagerId(parent.getId());
            else if(departments.size()==1)user.setManagerId(departments.get(0).getId());
            else org.slf4j.LoggerFactory.getLogger(DirectManagerRepair.class).warn("团队长 {} 的所属部门不明确，需要管理员指定部门老总",user.getId());
        }
    }
}
