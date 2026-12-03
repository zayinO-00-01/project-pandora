package com.projectpandora.api.user;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
class DirectManagerRepairTest {
 UserEntity user(long id,Role role,Long manager){var u=new UserEntity();ReflectionTestUtils.setField(u,"id",id);u.setRole(role);u.setManagerId(manager);return u;}
 @Test void restoresFounderAndDepartmentAndTeamChain(){
  var founder=user(1,Role.FOUNDER,9L);var head=user(2,Role.DEPT_HEAD,null);var team=user(3,Role.TEAM_LEAD,1L);
  DirectManagerRepair.repair(List.of(founder,head,team));
  assertThat(founder.getManagerId()).isNull();assertThat(head.getManagerId()).isEqualTo(1L);assertThat(team.getManagerId()).isEqualTo(2L);
 }
 @Test void keepsDepartmentFromExistingChainAndDoesNotGuessAcrossDepartments(){
  var f=user(1,Role.FOUNDER,null);var a=user(2,Role.DEPT_HEAD,1L);var b=user(3,Role.DEPT_HEAD,1L);var team=user(4,Role.TEAM_LEAD,5L);var intermediate=user(5,Role.TEAM_LEAD,3L);var unknown=user(6,Role.TEAM_LEAD,1L);
  DirectManagerRepair.repair(List.of(f,a,b,team,intermediate,unknown));
  assertThat(team.getManagerId()).isEqualTo(3L);assertThat(intermediate.getManagerId()).isEqualTo(3L);assertThat(unknown.getManagerId()).isEqualTo(1L);
 }
}
