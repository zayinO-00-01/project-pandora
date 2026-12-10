package com.projectpandora.api.crm;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CrmAccountLifecycle {
    private final CrmStore db;

    CrmAccountLifecycle(CrmStore db) { this.db = db; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void accountUnavailable(long administratorId, long userId, boolean disabled) {
        db.lock();
        int revoked = db.write("DELETE FROM crm_customer_visibility WHERE user_id=?", userId);
        int pending = db.write("UPDATE crm_services SET handover_required=TRUE WHERE owner_id=? AND status='PENDING'", userId);
        db.audit(administratorId, disabled ? "ACCOUNT_DISABLED" : "BUSINESS_ROLE_REMOVED",
            "user=" + userId + "; revokedCustomers=" + revoked + "; pendingServices=" + pending);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void founderDemoted(long administratorId, long userId) {
        db.lock();
        int pending = db.write("""
            UPDATE crm_services SET handover_required=TRUE
            WHERE owner_id=? AND status='PENDING' AND NOT EXISTS (
              SELECT 1 FROM crm_customer_visibility v WHERE v.user_id=? AND v.customer_id=crm_services.customer_id
            )
            """, userId, userId);
        db.audit(administratorId, "FOUNDER_ROLE_REMOVED", "user=" + userId + "; pendingServices=" + pending);
    }
}
