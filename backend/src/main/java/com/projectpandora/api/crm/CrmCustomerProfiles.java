package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;

import com.projectpandora.api.crm.CrmAccess.Scope;
import com.projectpandora.api.user.Role;
import com.projectpandora.api.notification.NotificationService;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CrmCustomerProfiles {
    static final Set<String> FIELDS = Set.of("name", "contactName", "phone", "companyName", "gender", "jobTitle", "idNumber", "email", "cooperation");
    private final CrmStore db;
    private final CrmAccess access;

    private final NotificationService notifications;

    CrmCustomerProfiles(CrmStore db, CrmAccess access, NotificationService notifications) {
        this.notifications = notifications;
        this.db = db;
        this.access = access;
    }

    record GrantInput(Long userId, Set<String> fields, String startsAt, String endsAt) {}
    record GrantRow(long customerId, long userId, String fieldCode, LocalDateTime startsAt, LocalDateTime endsAt) {}
    record Grant(long userId, Set<String> fields, LocalDateTime startsAt, LocalDateTime endsAt) {}

    private List<GrantRow> grants(String where, Object... arguments) {
        return db.rows(GrantRow.class, "SELECT customer_id,user_id,field_code,starts_at,ends_at FROM crm_customer_field_grants " + where,
            arguments);
    }

    private Grant group(List<GrantRow> rows) {
        var first = rows.get(0);
        var fields = new TreeSet<String>();
        rows.forEach(row -> fields.add(row.fieldCode()));
        return new Grant(first.userId(), Collections.unmodifiableSet(fields), first.startsAt(), first.endsAt());
    }

    Map<Long, Grant> active(Scope scope) {
        if (scope.founder()) return Map.of();
        var time = now();
        var byCustomer = new HashMap<Long, List<GrantRow>>();
        for (var row : grants("WHERE user_id=? AND starts_at<=? AND ends_at>?", scope.id(), time, time))
            byCustomer.computeIfAbsent(row.customerId(), key -> new ArrayList<>()).add(row);
        var result = new HashMap<Long, Grant>();
        byCustomer.forEach((customer, rows) -> result.put(customer, group(rows)));
        return result;
    }

    @Transactional(readOnly = true)
    public List<Grant> list(long customerId) {
        checkFounderAndCustomer(customerId);
        var byUser = new TreeMap<Long, List<GrantRow>>();
        for (var row : grants("WHERE customer_id=?", customerId))
            byUser.computeIfAbsent(row.userId(), key -> new ArrayList<>()).add(row);
        return byUser.values().stream().map(this::group).toList();
    }

    @Transactional
    public void save(long customerId, GrantInput input) {
        db.lock();
        var scope = checkFounderAndCustomer(customerId);
        if (input.userId() == null || input.fields() == null || input.fields().isEmpty()
            || input.fields().stream().anyMatch(field -> field == null || !FIELDS.contains(field)))
            throw bad("请选择员工和可见字段");
        if (scope.active(input.userId()).getRole() == Role.FOUNDER) throw bad("创始人已可查看完整资料");
        var start = parse(input.startsAt());
        var end = parse(input.endsAt());
        if (!end.isAfter(start)) throw bad("结束时间必须晚于开始时间");
        if (db.number("SELECT COUNT(*) FROM crm_customer_visibility WHERE customer_id=? AND user_id=?", customerId, input.userId()) == 0)
            throw conflict("请先开通该员工的客户可见权限");
        var previous = grants("WHERE customer_id=? AND user_id=?", customerId, input.userId());
        var current = new Grant(input.userId(), input.fields(), start, end);
        if (!previous.isEmpty() && current.equals(group(previous))) return;
        remove(customerId, input.userId());
        for (var field : input.fields()) db.write("""
            INSERT INTO crm_customer_field_grants(customer_id,user_id,field_code,starts_at,ends_at) VALUES (?,?,?,?,?)
            """, customerId, input.userId(), field, start, end);
        if (end.isAfter(now())) {
            var format = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            notifications.notifyReference(input.userId(), "crm-customer-grant", "客户档案查看授权",
                "创始人已授权你查看客户档案 #" + customerId + " 的指定资料。查看时间：" +
                    start.format(format) + " 至 " + end.format(format) + "（北京时间）。", customerId);
        }
        db.audit(scope.id(), "PROFILE_GRANT", "customer=" + customerId + "; user=" + input.userId() + "; fields=" + new TreeSet<>(input.fields())
            + "; starts=" + start + "; ends=" + end);
    }

    @Transactional
    public void revoke(long customerId, long userId) {
        db.lock();
        var scope = checkFounderAndCustomer(customerId);
        if (remove(customerId, userId) > 0)
            db.audit(scope.id(), "PROFILE_REVOKE", "customer=" + customerId + "; user=" + userId);
    }

    private Scope checkFounderAndCustomer(long customerId) {
        var scope = access.business();
        if (!scope.founder()) throw denied();
        if (db.number("SELECT COUNT(*) FROM crm_customers WHERE id=?", customerId) == 0) throw missing();
        return scope;
    }

    private int remove(long customerId, long userId) {
        return db.write("DELETE FROM crm_customer_field_grants WHERE customer_id=? AND user_id=?", customerId, userId);
    }

    private static LocalDateTime parse(String value) {
        if (value != null) {
            var iso = value.strip().replace(' ', 'T');
            LocalDateTime date = null;
            try { date = LocalDateTime.parse(iso); } catch (DateTimeParseException ignored) {
                try { date = OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.of(ZONE)).toLocalDateTime(); }
                catch (DateTimeParseException invalid) { /* Report invalid input at the boundary. */ }
            }
            if (date != null && date.getYear() >= 2000 && date.getYear() <= 2099) return date.withNano(0);
        }
        throw bad("请选择有效的授权时间");
    }
}
