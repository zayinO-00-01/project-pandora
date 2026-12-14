package com.projectpandora.api.notification;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<NotificationEntity,Long> {
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically=true)
    @Query("""
        delete from NotificationEntity n where n.taskId in
          (select t.id from TaskEntity t where t.dueAt <= :now)
          and (n.type in ('task_approval_pending','change_pending','done_pending','delete_pending')
               or (n.type='task-review' and n.title='任务待审核'))
        """)
    void clearOverdueRequests(@Param("now") java.time.Instant now);

    long deleteByTaskIdAndTypeAndTitle(Long taskId,String type,String title);
    long deleteByTaskIdAndType(Long taskId,String type);
    List<NotificationEntity> findByUserIdOrderByCreatedAtDescIdDesc(Long userId,Pageable pageable);
    @Query("select count(n) from NotificationEntity n where n.userId=:userId and n.readAt is null")
    long countUnread(@Param("userId") Long userId);
    List<NotificationEntity> findByUserIdAndReadAtIsNull(Long userId);
}
