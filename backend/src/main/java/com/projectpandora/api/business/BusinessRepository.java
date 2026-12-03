package com.projectpandora.api.business;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface BusinessRepository extends JpaRepository<BusinessRecord,Long> {
 List<BusinessRecord> findByOwnerIdInOrderByCreatedAtDesc(Collection<Long> ids);
 Optional<BusinessRecord> findByOwnerIdAndRequestId(Long owner,String requestId);
}
