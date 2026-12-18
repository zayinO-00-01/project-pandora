package com.projectpandora.api.task;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskEventRepository extends JpaRepository<TaskEventEntity,Long> {
    List<TaskEventEntity> findTop12ByTaskIdAndEventTypeInOrderByIdDesc(Long taskId,List<String> types);
    List<TaskEventEntity> findByTaskIdOrderByIdAsc(Long taskId);
    List<TaskEventEntity> findByTaskIdAndEventTypeOrderByIdDesc(Long taskId, String eventType);
}
