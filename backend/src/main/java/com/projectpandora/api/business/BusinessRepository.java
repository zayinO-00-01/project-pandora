package com.projectpandora.api.business;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.*;
public interface BusinessRepository extends JpaRepository<BusinessRecord,Long> {
 @Query("""
     select distinct r from BusinessRecord r left join fetch r.participantIds
     where (:activitiesOnly = false or r.kind = 'activity')
       and (r.ownerId in :owners or (r.kind = 'activity' and :viewer member of r.participantIds))
     order by r.createdAt desc, r.id desc
     """)
 List<BusinessRecord> findVisible(Collection<Long> owners,Long viewer,boolean activitiesOnly);
 Optional<BusinessRecord> findByOwnerIdAndRequestId(Long owner,String requestId);
}
