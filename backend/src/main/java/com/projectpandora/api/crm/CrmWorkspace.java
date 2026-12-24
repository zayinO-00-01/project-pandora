package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import com.projectpandora.api.crm.CrmAccess.Member;
import com.projectpandora.api.crm.CrmAccess.Scope;
import com.projectpandora.api.notification.NotificationService;
import com.projectpandora.api.user.Role;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CrmWorkspace {
    static final Set<String> SERVICE_KINDS = Set.of("VISIT", "BANQUET", "SALON", "SHOW", "OTHER");
    private final CrmStore db;
    private final CrmAccess access;
    private final NotificationService notifications;
    private final CrmCustomerProfiles profiles;

    CrmWorkspace(CrmStore db, CrmAccess access, NotificationService notifications, CrmCustomerProfiles profiles) {
        this.db = db;
        this.access = access;
        this.notifications = notifications;
        this.profiles = profiles;
    }

    record CustomerInput(String kind, String name, String contactName, String phone, String companyName, String gender,
                         String jobTitle, String idNumber, String email, String cooperation, Long parentId, Boolean annualPurchased, Integer annualCardLevel) {
        CustomerInput(String kind, String name, String contactName, String phone) {
            this(kind, name, contactName, phone, null, null, null, null, null, null, null, null, null);
        }
    }
    record Customer(long id, String kind, String name, String contactName, String phone, long createdBy,
                    LocalDateTime createdAt, String companyName, String gender, String jobTitle,
                    String idNumber, String email, String cooperation, Long parentId, boolean annualPurchased, Integer annualCardLevel) {}
    record CustomerView(long id, String kind, String name, String contactName, String phone,
                        boolean editable, boolean canRegisterService, LocalDateTime createdAt, String companyName,
                        String gender, String jobTitle, String idNumber, String email, String cooperation,
                        Set<String> allowedFields, LocalDateTime grantEndsAt, Long grantRemainingMillis, Long parentId, boolean annualPurchased, Integer annualCardLevel) {}
    record ServiceInput(Long customerId, String kind, LocalDateTime scheduledAt, String description, Set<Long> participantIds,
                        Set<Long> guestIds, Integer showLevel, String cardType) {
        ServiceInput(Long customer, String kind, LocalDateTime at, String description, Set<Long> people) {
            this(customer, kind, at, description, people, null, null, null);
        }
    }
    record ServiceRow(long id, long customerId, long ownerId, String kind, String status, LocalDateTime scheduledAt,
                      LocalDateTime actualAt, String description, long receivableCents, LocalDateTime createdAt,
                      boolean handoverRequired, Integer showLevel, String cardType) {}
    record LastNote(long serviceId,String detail) {}
    record Participant(long serviceId, long userId) {}
    record CustomerGrant(long customerId, boolean fullContact) {}
    record ServiceView(long id, long customerId, String customerName, Member owner, String kind, String status,
                       LocalDateTime scheduledAt, LocalDateTime actualAt, String description, List<Member> participants,
                       String paymentStatus, boolean editable, boolean canTransfer, boolean canCorrect, boolean handoverRequired, Integer showLevel, String cardType, List<Member> guests, boolean confirmed, String latestNote) {}
    record Event(long id, Long customerId, long actorId, String eventType, String detail, LocalDateTime recordedAt) {}
    record EventView(long id, String actor, String eventType, String detail, LocalDateTime recordedAt) {}
    record TaskLink(long id, String title) {}
    record ServiceDetail(ServiceView service, List<EventView> history, List<TaskLink> tasks, List<Member> transferCandidates) {}
    record CustomerDetail(CustomerView customer, List<ServiceView> services) {}
    record ChangeStatus(String status, LocalDateTime actualAt) {}
    record Transfer(Long ownerId, String reason) {}
    record Correction(Long customerId, Long ownerId, LocalDateTime actualAt, String description, String reason) {}
    record Match(String name, String phone) {}
    record Payment(long serviceId, long net) {}

    private record Visibility(List<ServiceRow> services, Map<Long, Set<Long>> participants,
                              Map<Long, List<ServiceRow>> servicesByCustomer,
                              Map<Long, Boolean> customerGrants, Map<Long, Long> balances,
                              Map<Long, CrmCustomerProfiles.Grant> profileGrants, Map<Long,List<Member>> guests, Set<Long> confirmed, Map<Long,String> notes) {}

    private Visibility visibility(Scope scope) {
        var services = db.rows(ServiceRow.class, "SELECT * FROM crm_services ORDER BY scheduled_at DESC,id DESC");
        Map<Long, Set<Long>> participants = new HashMap<>();
        for (var p : db.rows(Participant.class, "SELECT service_id,user_id FROM crm_service_members"))
            participants.computeIfAbsent(p.serviceId(), k -> new HashSet<>()).add(p.userId());
        Map<Long, List<ServiceRow>> grouped = new HashMap<>();
        services.forEach(s -> grouped.computeIfAbsent(s.customerId(), k -> new ArrayList<>()).add(s));
        var grants = new HashMap<Long, Boolean>();
        for (var grant : db.rows(CustomerGrant.class,
            "SELECT customer_id,full_contact FROM crm_customer_visibility WHERE user_id=?", scope.id()))
            grants.put(grant.customerId(), grant.fullContact());
        Map<Long, Long> balances = new HashMap<>();
        for (var p : db.rows(Payment.class, """
            SELECT service_id,SUM(CASE WHEN direction='RECEIPT' THEN amount_cents ELSE -amount_cents END) AS net
            FROM crm_cash WHERE service_id IS NOT NULL GROUP BY service_id
            """)) balances.put(p.serviceId(), p.net());
        var guests = new HashMap<Long,List<Member>>();
        for (var p : db.rows(Participant.class, "SELECT service_id,user_id FROM crm_service_guests ORDER BY user_id"))
            guests.computeIfAbsent(p.serviceId(), k -> new ArrayList<>()).add(new Member(p.userId(),scope.name(p.userId())));
        var confirmed=Set.copyOf(db.values(Long.class,"SELECT service_id FROM crm_service_confirmations"));
        Map<Long,String> notes=new HashMap<>();
        for(var entry:db.rows(LastNote.class,"""
            SELECT e.service_id,e.detail FROM crm_service_events e
            JOIN crm_services s ON e.service_id=s.id AND e.customer_id=s.customer_id
            WHERE e.event_type='NOTE' AND e.id=(SELECT MAX(n.id) FROM crm_service_events n
            WHERE n.service_id=s.id AND n.customer_id=s.customer_id AND n.event_type='NOTE')
            """)) notes.put(entry.serviceId(),entry.detail());
        return new Visibility(services, participants, grouped, grants, balances, profiles.active(scope), guests,confirmed,notes);
    }

    private boolean visible(Scope scope, Visibility all, ServiceRow service) {
        return (scope.founder() || all.customerGrants().containsKey(service.customerId()))
            && (scope.maySeeOwner(service.ownerId()) || all.participants().getOrDefault(service.id(), Set.of()).contains(scope.id()));
    }

    private boolean visible(Scope scope, Visibility all, Customer customer) {
        return scope.founder() || all.customerGrants().containsKey(customer.id());
    }

    private CustomerView view(Scope scope, Visibility all, Customer row) {
        var grant = all.profileGrants().get(row.id());
        long remaining = grant == null ? 0 : Duration.between(LocalDateTime.now(ZoneId.of(ZONE)), grant.endsAt()).toMillis();
        if (remaining <= 0) grant = null;
        var fields = new HashSet<>(scope.founder() ? CrmCustomerProfiles.FIELDS : grant == null ? Set.<String>of() : grant.fields());
        if (Boolean.TRUE.equals(all.customerGrants().get(row.id()))) fields.addAll(Set.of("contactName", "phone"));
        return customerView(row, fields, scope.founder(), true, grant == null ? null : grant.endsAt(), grant == null ? null : remaining);
    }

    static CustomerView customerView(Customer row, boolean full, boolean editable, boolean canRegisterService) {
        return customerView(row, full ? Set.of("contactName", "phone") : Set.of(), editable, canRegisterService, null, null);
    }

    private static CustomerView customerView(Customer row, Set<String> fields, boolean editable,
                                             boolean canRegisterService, LocalDateTime grantEndsAt, Long remaining) {
        String phone = row.phone(), contact = row.contactName();
        if (!fields.contains("phone")) phone = phone.isBlank() ? "" : "****" + (phone.length() > 4 ? phone.substring(phone.length() - 4) : "");
        if (!fields.contains("name") && !fields.contains("contactName"))
            contact = contact.isBlank() ? "" : contact.substring(0, contact.offsetByCodePoints(0, 1)) + "**";
        var allowed = new HashSet<>(fields);
        allowed.add("gender");
        if (fields.contains("contactName")) allowed.add("name"); // 0.10.54 uses name for the contact field too.
        return new CustomerView(row.id(), row.kind(), row.name(), contact, phone, editable, canRegisterService, row.createdAt(),
            visibleField(fields, "companyName", row.companyName()), row.gender(),
            visibleField(fields, "jobTitle", row.jobTitle()), visibleField(fields, "idNumber", row.idNumber()),
            visibleField(fields, "email", row.email()), visibleField(fields, "cooperation", row.cooperation()), Set.copyOf(allowed), grantEndsAt, remaining, fields.contains("companyName") ? row.parentId() : null, row.annualPurchased(), row.annualPurchased()?row.annualCardLevel():null);
    }

    private static String visibleField(Set<String> fields, String key, String value) {
        return fields.contains(key) ? value : "";
    }

    @Transactional(readOnly = true)
    public List<CustomerView> customers(String search) {
        var scope = access.business();
        var all = visibility(scope);
        String q = key(optional(search, 120, "搜索内容"));
        return db.rows(Customer.class, "SELECT * FROM crm_customers ORDER BY name_key,id").stream()
            .filter(c -> visible(scope, all, c))
            .map(c -> view(scope, all, c))
            .filter(c -> q.isEmpty() || key(c.name()).contains(q) || key(c.contactName()).contains(q) || key(c.phone()).contains(q))
            .toList();
    }

    @Transactional(readOnly = true)
    public CustomerDetail detail(long id) {
        var scope = access.business();
        var all = visibility(scope);
        var customer = visibleCustomer(scope, all, id);
        return new CustomerDetail(view(scope, all, customer), all.servicesByCustomer().getOrDefault(id, List.of())
            .stream().filter(s -> visible(scope, all, s)).map(s -> view(scope, all, s, customer)).toList());
    }

    Customer customer(long id) {
        return db.one(Customer.class, "SELECT * FROM crm_customers WHERE id=?", id).orElseThrow(CrmStore::missing);
    }
    private Customer visibleCustomer(Scope scope, Visibility all, long id) {
        var customer = customer(id);
        if (!visible(scope, all, customer)) throw missing();
        return customer;
    }
    private void checkServiceCustomer(Scope scope, Visibility all, long id) {
        visibleCustomer(scope, all, id);
    }

    static CustomerInput clean(CustomerInput input) {
        if (!"PERSON".equals(input.kind()) && !"COMPANY".equals(input.kind())) throw bad("请选择客户类型");
        String name = required(input.name(), 120, "客户名称");
        String contact = "COMPANY".equals(input.kind()) ? required(input.contactName(), 120, "企业对接人") : "";
        String phone = optional(input.phone(), 30, "联系电话");
        boolean mobile=phone.matches("(?:[+]86[ -]?)?1[3-9][0-9]{9}");
        // Existing customer records can also carry North American numbers (+1 or local format).
        boolean northAmerican=phone.matches("(?:[+]1[ -]?)?[2-9][0-9]{2}[ -]?[2-9][0-9]{2}[ -]?[0-9]{4}");
        boolean landline=input.kind().equals("COMPANY") && phone.matches("(?:(?:0[1-9][0-9]{1,2}[ -]?|[(]0[1-9][0-9]{1,2}[)])[0-9]{7,8}|[0-9]{8})");
        if (!phone.isEmpty() && !mobile && !northAmerican && !landline)
            throw bad(input.kind().equals("PERSON") ? "请填写11位国内手机号或有效的北美号码" : "请填写手机号、8位座机或带区号的座机，不含分机");
        String email=cleanEmail(input.email());
        String identity=profileField(input.idNumber(),32,"身份证号");
        if(identity!=null && !identity.isEmpty()) identity=com.projectpandora.api.user.ProfileRules.normalizeIdCard(identity);
        String gender=profileField(input.gender(),16,"性别");
        if (gender!=null && !Set.of("","男","女","未填写").contains(gender)) throw bad("请选择有效性别");
        if (input.annualCardLevel()!=null &&
            (input.annualCardLevel()<1 || input.annualCardLevel()>3 || !Boolean.TRUE.equals(input.annualPurchased())))
            throw bad("请选择有效的年卡等级");
        return new CustomerInput(input.kind(), name, contact, phone, profileField(input.companyName(), 120, "公司"),
            gender, profileField(input.jobTitle(), 120, "职务"),
            identity, email,
            profileField(input.cooperation(), 32, "合作状态"),input.parentId(),input.annualPurchased(),input.annualCardLevel());
    }
    static String cleanEmail(String value) {
        String email=profileField(value,254,"邮箱");
        if(email!=null && !email.isEmpty() && (email.indexOf('@')>64 ||
            !email.matches("[A-Za-z0-9_+%-]+(?:[.][A-Za-z0-9_+%-]+)*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?[.])+[A-Za-z]{2,63}")))
            throw bad("邮箱格式不正确");
        return email;
    }
    private static String profileField(String value, int max, String label) {
        return value == null ? null : optional(value, max, label);
    }
    static String phoneKey(String value) { return value.replaceAll("[^0-9]", ""); }

    List<Customer> matches(String kind, String name, String phone, long exclude) {
        String normalizedName = key(name), normalizedPhone = phoneKey(phone);
        return db.rows(Customer.class, """
            SELECT * FROM crm_customers WHERE id<>? AND
             ((?<>'' AND phone_key=?) OR (kind=? AND ?<>'' AND name_key=?))
            ORDER BY id
            """, exclude, normalizedPhone, normalizedPhone, kind, normalizedName, normalizedName);
    }
    List<Customer> duplicates(CustomerInput input, long exclude) {
        String phone = phoneKey(input.phone());
        return matches(input.kind(), input.name(), input.phone(), exclude).stream()
            .filter(c -> c.kind().equals(input.kind()))
            .filter(c -> c.kind().equals("COMPANY") ||
                phone.isEmpty() || c.phone().isEmpty() || phone.equals(phoneKey(c.phone())))
            .toList();
    }

    long insertCustomer(CustomerInput input, long owner) {
        return db.insert("""
            INSERT INTO crm_customers (kind,name,contact_name,phone,name_key,phone_key,created_by,created_at)
            VALUES (?,?,?,?,?,?,?,?)
            """, input.kind(), input.name(), input.contactName(), input.phone(), key(input.name()), phoneKey(input.phone()), owner, now());
    }

    @Transactional
    public CustomerView saveCustomer(Long id, CustomerInput input) {
        db.lock();
        var scope = access.business();
        var all = visibility(scope);
        var clean = clean(input);
        if (!scope.founder()) throw denied();
        if (id != null) customer(id);
        if(clean.idNumber()!=null && !clean.idNumber().isEmpty() &&
            db.number("SELECT COUNT(*) FROM crm_customers WHERE id_number=? AND id<>?",clean.idNumber(),id==null?0:id)>0)
            throw conflict("该身份证号已登记，请核对客户档案");
        var duplicates = duplicates(clean, id == null ? 0 : id);
        if (!duplicates.isEmpty()) {
            if (duplicates.stream().anyMatch(c -> visible(scope, all, c)))
                throw conflict("已有疑似重复客户，请使用已有客户或请指定运营人员复核");
            throw conflict("发现疑似重复客户，请交指定运营人员核对并关联");
        }
        if (id == null) id = insertCustomer(clean, scope.id());
        else db.write("UPDATE crm_customers SET kind=?,name=?,contact_name=?,phone=?,name_key=?,phone_key=? WHERE id=?",
            clean.kind(), clean.name(), clean.contactName(), clean.phone(), key(clean.name()), phoneKey(clean.phone()), id);
        db.write("""
            UPDATE crm_customers SET company_name=COALESCE(?,company_name),gender=COALESCE(?,gender),
                job_title=COALESCE(?,job_title),id_number=COALESCE(?,id_number),email=COALESCE(?,email),
                cooperation=COALESCE(?,cooperation) WHERE id=?
            """, clean.companyName(), clean.gender(), clean.jobTitle(), clean.idNumber(), clean.email(), clean.cooperation(), id);
        if (clean.parentId()!=null) {
            Long parent=clean.parentId()==0 ? null : clean.parentId();
            Set<Long> path=new HashSet<>();
            path.add(id);
            for (Long current=parent;current!=null;) {
                if (!path.add(current)) throw bad("公司不能循环隶属");
                var company=customer(current);
                if (!company.kind().equals("COMPANY")) throw bad("请选择公司档案");
                current=company.parentId();
            }
            db.write("UPDATE crm_customers SET parent_id=? WHERE id=?",parent,id);
        }
        if (!clean.kind().equals("COMPANY") && db.number("SELECT COUNT(*) FROM crm_customers WHERE parent_id=?",id)>0)
            throw conflict("请先解除下属档案");
        if (Boolean.FALSE.equals(clean.annualPurchased())) {
            db.write("UPDATE crm_customers SET annual_purchased=FALSE,annual_card_level=NULL WHERE id=?",id);
        } else if (Boolean.TRUE.equals(clean.annualPurchased())) {
            db.write("UPDATE crm_customers SET annual_purchased=TRUE,annual_card_level=COALESCE(?,annual_card_level) WHERE id=?",
                clean.annualCardLevel(),id);
        }
        return view(scope, visibility(scope), customer(id));
    }

    record AccessChange(Boolean visible, Boolean fullContact, Set<String> fields, String startsAt, String endsAt) {}
    @Transactional
    public void updateAccess(long customerId, long userId, AccessChange change) {
        db.lock();
        if (change.visible()==null || change.fields()==null || change.fullContact()==null) throw bad("请核对授权范围");
        setViewer(customerId,userId,change.visible());
        if (!change.visible()) return;
        setContactViewer(customerId,userId,change.fullContact());
        if (change.fields().isEmpty()) profiles.revoke(customerId,userId);
        else profiles.save(customerId,new CrmCustomerProfiles.GrantInput(userId,change.fields(),change.startsAt(),change.endsAt()));
    }

    record Dashboard(List<Long> followCustomerIds, List<Long> pendingServiceIds, List<Long> confirmedServiceIds,
                     List<ServiceView> services, List<CrmCommerce.Entitlement> entitlements, boolean canAssignPlan) {}
    @Transactional(readOnly=true)
    public Dashboard dashboard(CrmCommerce commerce) {
        var scope=access.business();
        var rows=services("",null);
        var confirmed=new HashSet<>(db.values(Long.class,"SELECT service_id FROM crm_service_confirmations"));
        var pending=rows.stream().filter(r -> "PENDING".equals(r.status())).toList();
        return new Dashboard(pending.stream().map(ServiceView::customerId).distinct().toList(),
            pending.stream().map(ServiceView::id).filter(id -> !confirmed.contains(id)).toList(),
            pending.stream().map(ServiceView::id).filter(confirmed::contains).toList(), rows,
            commerce.entitlements(rows.stream().map(ServiceView::id).collect(java.util.stream.Collectors.toSet())),
            scope.founder() || scope.may(CrmAccess.IMPORT));
    }
    @Transactional
    public void confirmArrangement(long id) {
        db.lock();
        var scope=access.business();
        var row=visibleService(scope,visibility(scope),id);
        if (!scope.maySeeOwner(row.ownerId())) throw denied();
        if (!"PENDING".equals(row.status())) throw conflict("只能确认待服务的安排");
        if (db.number("SELECT COUNT(*) FROM crm_service_confirmations WHERE service_id=?",id)==0) {
            db.write("INSERT INTO crm_service_confirmations(service_id,actor_id,confirmed_at) VALUES (?,?,?)",id,scope.id(),now());
            event(id,row.customerId(),scope,"CONFIRMED","已确认接待安排");
            db.audit(scope.id(),"CONFIRM_SERVICE","service="+id);
        }
    }

    List<Long> viewers(long customerId) {
        if (!access.business().founder()) throw denied();
        customer(customerId);
        return db.values(Long.class, "SELECT user_id FROM crm_customer_visibility WHERE customer_id=? ORDER BY user_id", customerId);
    }

    List<Long> contactViewers(long customerId) {
        if (!access.business().founder()) throw denied();
        customer(customerId);
        return db.values(Long.class, "SELECT user_id FROM crm_customer_visibility WHERE customer_id=? AND full_contact=TRUE ORDER BY user_id", customerId);
    }

    @Transactional
    public void setContactViewer(long customerId, long userId, boolean granted) {
        db.lock();
        var scope = access.business();
        if (!scope.founder()) throw denied();
        customer(customerId);
        if (granted) {
            scope.active(userId);
            if (!canSeeCustomer(userId, customerId)) throw conflict("请先开通该员工的客户可见权限");
        }
        if (db.write("""
            UPDATE crm_customer_visibility SET full_contact=? WHERE customer_id=? AND user_id=? AND full_contact<>?
            """, granted, customerId, userId, granted) > 0) {
            db.audit(scope.id(), granted ? "CONTACT_GRANT" : "CONTACT_REVOKE", "customer=" + customerId + "; user=" + userId);
        }
    }

    @Transactional
    public void setViewer(long customerId, long userId, boolean granted) {
        db.lock();
        var scope = access.business();
        if (!scope.founder()) throw denied();
        customer(customerId);
        if (granted) {
            if (scope.active(userId).getRole() == Role.FOUNDER) throw bad("创始人已可查看全部客户");
            if (!canSeeCustomer(userId, customerId)) {
                db.write("INSERT INTO crm_customer_visibility (customer_id,user_id,granted_by) VALUES (?,?,?)",
                    customerId, userId, scope.id());
                db.write("""
                    UPDATE crm_services SET handover_required=FALSE
                    WHERE customer_id=? AND owner_id=? AND status='PENDING' AND handover_required=TRUE
                    """, customerId, userId);
                db.audit(scope.id(), "CUSTOMER_GRANT", "customer=" + customerId + "; user=" + userId);
            }
        } else if (canSeeCustomer(userId, customerId)) {
            if (db.number("SELECT COUNT(*) FROM crm_services WHERE customer_id=? AND owner_id=? AND status='PENDING'", customerId, userId) > 0)
                throw conflict("该员工还有此客户的待服务，请先在 App 转交负责人");
            if (scope.users().get(userId) != null && !scope.users().get(userId).isDisabled()
                && access.permissions(userId).contains(CrmAccess.FINANCE)
                && CrmCommerce.hasOutstandingReceivable(db, customerId)
                && !access.hasOtherFinanceHandler(userId, customerId))
                throw conflict("该客户还有未结款项，请先为另一位有财务权限的员工开通客户可见权限");
            profiles.revoke(customerId,userId);
            db.write("DELETE FROM crm_customer_visibility WHERE customer_id=? AND user_id=?", customerId, userId);
            db.audit(scope.id(), "CUSTOMER_REVOKE", "customer=" + customerId + "; user=" + userId);
        }
    }

    boolean canSeeCustomer(long userId, long customerId) {
        return db.number("SELECT COUNT(*) FROM crm_customer_visibility WHERE customer_id=? AND user_id=?", customerId, userId) > 0;
    }

    boolean canSeeCustomer(Scope scope, long customerId) {
        return scope.founder() || canSeeCustomer(scope.id(), customerId);
    }

    boolean canSeeFullContact(Scope scope, long customerId) {
        return scope.founder() || db.number("""
            SELECT COUNT(*) FROM crm_customer_visibility WHERE user_id=? AND customer_id=? AND full_contact=TRUE
            """, scope.id(), customerId) > 0;
    }

    ServiceRow service(long id) {
        return db.one(ServiceRow.class, "SELECT * FROM crm_services WHERE id=?", id).orElseThrow(CrmStore::missing);
    }
    private ServiceRow visibleService(Scope scope, Visibility all, long id) {
        var row = service(id);
        if (!visible(scope, all, row)) throw missing();
        return row;
    }
    private ServiceRow owned(Scope scope, long id) {
        var row = visibleService(scope, visibility(scope), id);
        if (row.ownerId() != scope.id()) throw denied();
        return row;
    }
    void checkCustomer(Scope scope, long id) {
        if (!canSeeCustomer(scope, id)) throw missing();
        customer(id);
    }
    ServiceRow ownedService(Scope scope, long id) { return owned(scope, id); }
    boolean canSeeService(Scope scope, long id) {
        var all = visibility(scope);
        return all.services().stream().anyMatch(s -> s.id() == id && visible(scope, all, s));
    }
    private boolean canTransfer(Scope scope, ServiceRow row) {
        var owner = scope.users().get(row.ownerId());
        return row.status().equals("PENDING") && (scope.founder() || row.ownerId() == scope.id()
            || (owner != null && owner.isDisabled() && scope.may(CrmAccess.SERVICE)));
    }
    static String paymentStatus(long due, long net) {
        return due == 0 ? "NOT_APPLICABLE" : net <= 0 ? "UNPAID" : net < due ? "PARTIAL" : "PAID";
    }
    private ServiceView view(Scope scope, Visibility all, ServiceRow row, Customer customer) {
        var people = all.participants().getOrDefault(row.id(), Set.of()).stream().sorted()
            .map(id -> new Member(id, scope.name(id))).toList();
        return new ServiceView(row.id(), row.customerId(), customer.name(),
            new Member(row.ownerId(), scope.name(row.ownerId())), row.kind(), row.status(), row.scheduledAt(), row.actualAt(),
            row.description(), people, paymentStatus(row.receivableCents(), all.balances().getOrDefault(row.id(), 0L)),
            row.ownerId() == scope.id(), canTransfer(scope, row), "COMPLETED".equals(row.status()) && scope.may(CrmAccess.SERVICE),
            scope.founder() && row.status().equals("PENDING") && row.handoverRequired(), row.showLevel(), row.cardType(), all.guests().getOrDefault(row.id(),List.of()), all.confirmed().contains(row.id()),
            scope.founder() || all.customerGrants().containsKey(row.customerId()) ? all.notes().get(row.id()) : null);
    }
    @Transactional(readOnly = true)
    public List<ServiceView> services(String status, Long employee) {
        var scope = access.business();
        var all = visibility(scope);
        var customers = new HashMap<Long, Customer>();
        return all.services().stream().filter(row -> visible(scope, all, row))
            .filter(row -> status == null || status.isBlank() || status.equals(row.status()))
            .filter(row -> employee == null || employee == row.ownerId() || all.participants().getOrDefault(row.id(), Set.of()).contains(employee))
            .map(row -> view(scope, all, row, customers.computeIfAbsent(row.customerId(), this::customer))).toList();
    }
    @Transactional(readOnly = true)
    public ServiceDetail serviceDetail(long id) { return serviceDetail(access.business(), id); }

    private ServiceDetail serviceDetail(Scope scope, long id) {
        var all = visibility(scope);
        var row = visibleService(scope, all, id);
        var events = db.rows(Event.class, "SELECT * FROM crm_service_events WHERE service_id=? ORDER BY id DESC", id).stream()
            .filter(e -> scope.founder() || (e.customerId() != null && all.customerGrants().containsKey(e.customerId())))
            .filter(e -> !"TASK_LINKED".equals(e.eventType()))
            .map(e -> new EventView(e.id(), scope.name(e.actorId()), e.eventType(), e.detail(), e.recordedAt())).toList();
        var candidates = canTransfer(scope, row) ? transferCandidates(scope, row) : List.<Member>of();
        return new ServiceDetail(view(scope, all, row, customer(row.customerId())), events, List.of(), candidates);
    }
    private List<Member> transferCandidates(Scope scope, ServiceRow row) {
        var viewers = Set.copyOf(db.values(Long.class, "SELECT user_id FROM crm_customer_visibility WHERE customer_id=?", row.customerId()));
        return scope.users().values().stream()
            .filter(user -> user.getId() != row.ownerId() && !user.isDisabled() && user.getRole() != Role.ADMIN)
            .filter(user -> user.getRole() == Role.FOUNDER || viewers.contains(user.getId()))
            .map(user -> new Member(user.getId(), scope.name(user.getId())))
            .sorted(Comparator.comparing(Member::name).thenComparingLong(Member::id))
            .toList();
    }
    private void event(long id, long customerId, Scope scope, String type, String text) {
        db.write("INSERT INTO crm_service_events (service_id,customer_id,actor_id,event_type,detail,recorded_at) VALUES (?,?,?,?,?,?)",
            id, customerId, scope.id(), type, text, now());
    }
    private Set<Long> participants(Scope scope, long customerId, Set<Long> ids, Set<Long> prior) {
        var people = ids == null ? Set.<Long>of() : ids;
        if (people.size() > 30 || people.stream().anyMatch(Objects::isNull)) throw bad("最多选择 30 位有效参与人");
        if (prior.containsAll(people)) return people;
        var viewers = Set.copyOf(db.values(Long.class, "SELECT user_id FROM crm_customer_visibility WHERE customer_id=?", customerId));
        var missing = people.stream().filter(id -> !prior.contains(id))
            .filter(id -> scope.active(id).getRole() != Role.FOUNDER && !viewers.contains(id))
            .map(scope::name).sorted().toList();
        if (!missing.isEmpty()) throw bad(String.join("、", missing) + "尚无客户可见权限，请先由创始人授权。");
        return people;
    }
    private void saveParticipants(long id, Set<Long> people) {
        for (long person : people) db.write("INSERT INTO crm_service_members (service_id,user_id) VALUES (?,?)", id, person);
    }
    private static LocalDateTime scheduled(LocalDateTime value) {
        if (value == null || value.getYear() < 2000 || value.getYear() > 2099) throw bad("请选择有效的服务时间");
        return value.withNano(0);
    }
    private static LocalDateTime occurred(LocalDateTime value) {
        value = value == null ? now() : scheduled(value);
        if (value.isAfter(now())) throw bad("实际服务时间不能晚于现在");
        return value;
    }
    private void checkCashClassification(ServiceRow previous, long customerId, String kind) {
        if ((customerId != previous.customerId() || !kind.equals(previous.kind()))
            && db.number("SELECT COUNT(*) FROM crm_cash WHERE service_id=?", previous.id()) > 0)
            throw conflict("已有收退款流水，不能更换客户或业务类型");
        if (customerId != previous.customerId() && previous.receivableCents() > 0)
            throw conflict("此服务已设应收，请先由财务核对并将原应收金额设为 0，再更换客户");
    }
    private static void checkDescription(ServiceRow previous, long customerId, String description) {
        if (customerId != previous.customerId() && key(previous.description()).equals(key(description)))
            throw conflict("更换客户时请填写新客户的服务说明");
    }
    @Transactional
    public ServiceDetail saveService(Long id, ServiceInput input) {
        db.lock();
        var scope = access.business();
        if (input.customerId() == null) throw bad("请选择客户");
        var all = visibility(scope);
        var previous = id == null ? null : visibleService(scope, all, id);
        if (previous != null) {
            if (previous.ownerId() != scope.id()) throw denied();
            if (!previous.status().equals("PENDING")) throw conflict("只有待服务记录可以编辑");
        }
        if (previous == null || previous.customerId() != input.customerId())
            checkServiceCustomer(scope, all, input.customerId());
        if (input.kind() == null || !SERVICE_KINDS.contains(input.kind())) throw bad("请选择业务类型");
        var date = scheduled(input.scheduledAt());
        var existing = previous != null && previous.customerId() == input.customerId()
            ? all.participants().getOrDefault(id, Set.of()) : Set.<Long>of();
        var people = participants(scope, input.customerId(), input.participantIds(), existing);
        String text = required(input.description(), 2000, "服务说明");
        if (id == null) {
            id = db.insert("""
                INSERT INTO crm_services (customer_id,owner_id,kind,status,scheduled_at,description,created_at)
                VALUES (?,?,?,'PENDING',?,?,?)
                """, input.customerId(), scope.id(), input.kind(), date, text, now());
            event(id, input.customerId(), scope, "CREATED", "登记服务");
        } else {
            checkCashClassification(previous, input.customerId(), input.kind());
            checkDescription(previous, input.customerId(), text);
            if (input.customerId() != previous.customerId())
                event(id, previous.customerId(), scope, "UPDATED", "原说明：" + previous.description());
            db.write("DELETE FROM crm_service_confirmations WHERE service_id=?",id);
            db.write("UPDATE crm_services SET customer_id=?,kind=?,scheduled_at=?,description=? WHERE id=?",
                input.customerId(), input.kind(), date, text, id);
            db.write("DELETE FROM crm_service_members WHERE service_id=?", id);
            event(id, input.customerId(), scope, "UPDATED", "修改服务安排");
        }
        var guests = input.guestIds();
        if (guests == null) guests = all.guests().getOrDefault(id,List.of()).stream().map(Member::id).collect(java.util.stream.Collectors.toSet());
        if (!guests.isEmpty() && !"OTHER".equals(input.kind())) throw bad("只有普通活动可邀请员工");
        for (Long guest : guests) {
            if (guest == null || people.contains(guest) || guest == scope.id()) throw bad("接待人员和负责人不可同时作为参加对象");
            scope.active(guest);
        }
        boolean show = "SHOW".equals(input.kind());
        Integer level = show ? Objects.requireNonNullElse(input.showLevel(), previous!=null && previous.showLevel()!=null ? previous.showLevel() : 2) : null;
        String card = show ? Objects.requireNonNullElse(input.cardType(), previous!=null && previous.cardType()!=null ? previous.cardType() : "THEATRE") : null;
        if (show && (level<1 || level>3 || !Set.of("THEATRE","MUSIC").contains(card))) throw bad("请选择演出等级和年卡类型");
        db.write("UPDATE crm_services SET show_level=?,card_type=? WHERE id=?",level,card,id);
        db.write("DELETE FROM crm_service_guests WHERE service_id=?",id);
        for (long guest : guests) db.write("INSERT INTO crm_service_guests(service_id,user_id) VALUES (?,?)",id,guest);
        saveParticipants(id, people);
        if (scope.founder()) {
            var time = date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            for (long person : people) {
                if (person == scope.id() || existing.contains(person)) continue;
                notifications.notifyReference(person, "crm-service-assigned", "新的接待任务",
                    "创始人已安排你参与接待，计划时间为 " + time + "（北京时间）。请查看服务安排。", id);
            }
        }
        return serviceDetail(scope, id);
    }
    @Transactional
    public ServiceDetail status(long id, ChangeStatus input) {
        db.lock();
        var scope = access.business();
        var row = owned(scope, id);
        if (!row.status().equals("PENDING")) throw conflict("服务已结束，不能重复提交状态");
        boolean completed = "COMPLETED".equals(input.status());
        if (!completed && !"CANCELLED".equals(input.status())) throw bad("只能完成或取消待服务记录");
        db.write("UPDATE crm_services SET status=?,actual_at=?,handover_required=FALSE WHERE id=?", input.status(), completed ? occurred(input.actualAt()) : null, id);
        event(id, row.customerId(), scope, completed ? "COMPLETED" : "CANCELLED", completed ? "完成服务" : "取消服务");
        return serviceDetail(scope, id);
    }
    @Transactional
    public void transfer(long id, Transfer input) {
        db.lock();
        var scope = access.business();
        var row = visibleService(scope, visibility(scope), id);
        if (!canTransfer(scope, row)) throw conflict("该服务不能转交");
        if (input.ownerId() == null || input.ownerId() == row.ownerId()) throw bad("请选择新的负责人");
        if (db.number("SELECT COUNT(*) FROM crm_service_guests WHERE service_id=? AND user_id=?",id,input.ownerId())>0)
            throw bad("参加活动的员工不能同时负责接待");
        var recipient = scope.active(input.ownerId());
        if (recipient.getRole() != Role.FOUNDER && !canSeeCustomer(recipient.getId(), row.customerId()))
            throw bad("请先由创始人给新负责人开通此客户的访问权限");
        String reason = required(input.reason(), 500, "转交原因");
        db.write("DELETE FROM crm_service_confirmations WHERE service_id=?",id);
        db.write("UPDATE crm_services SET owner_id=?,handover_required=FALSE WHERE id=?", input.ownerId(), id);
        event(id, row.customerId(), scope, "TRANSFERRED", scope.name(row.ownerId()) + " → " + scope.name(input.ownerId()) + "：" + reason);
        notifications.notifyReference(input.ownerId(), "crm-service-transfer", "有服务转交给你",
            "请打开详情查看并跟进服务。", id);
    }
    @Transactional
    public ServiceDetail addNote(long id, String note) {
        db.lock();
        var scope = access.business();
        var all=visibility(scope);
        var row=visibleService(scope,all,id);
        if(row.ownerId()!=scope.id() && !all.participants().getOrDefault(id,Set.of()).contains(scope.id())) throw denied();
        if("CANCELLED".equals(row.status())) throw conflict("已取消的服务不可上传");
        event(id, row.customerId(), scope, "NOTE", required(note, 2000, "跟进备注"));
        return serviceDetail(scope, id);
    }
    @Transactional
    public void correct(long id, Correction input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.SERVICE);
        var all = visibility(scope);
        var row = visibleService(scope, all, id);
        if (!row.status().equals("COMPLETED")) throw conflict("仅能更正已完成的服务");
        if (input.actualAt() == null) throw bad("请填写实际服务时间");
        var date = occurred(input.actualAt());
        String text = required(input.description(), 2000, "服务说明");
        String reason = required(input.reason(), 400, "更正原因");
        long customer = input.customerId() == null ? row.customerId() : input.customerId();
        long owner = input.ownerId() == null ? row.ownerId() : input.ownerId();
        if (owner != row.ownerId()) {
            scope.active(owner);
            if (all.guests().getOrDefault(id,List.of()).stream().anyMatch(guest -> guest.id() == owner))
                throw bad("活动参加对象不能同时担任负责人");
        }
        boolean changedCustomer = customer != row.customerId();
        if (owner == scope.id() && (changedCustomer || owner != row.ownerId())) checkServiceCustomer(scope, all, customer);
        else if (changedCustomer) visibleCustomer(scope, all, customer);
        if ((changedCustomer || owner != row.ownerId()) && scope.users().get(owner).getRole() != Role.FOUNDER
            && !canSeeCustomer(owner, customer)) throw bad("请先由创始人给负责人开通此客户的访问权限");
        if (date.equals(row.actualAt()) && text.equals(row.description()) && !changedCustomer && owner == row.ownerId()) return;
        if ((changedCustomer || !date.equals(row.actualAt())) && db.number("SELECT COUNT(*) FROM crm_card_uses WHERE service_id=? AND (automatic=FALSE OR reversed_at IS NOT NULL)", id) > 0)
            throw conflict("已登记年卡使用的服务不能更改客户或实际时间");
        checkCashClassification(row, customer, row.kind());
        checkDescription(row, customer, text);
        if (changedCustomer) participants(scope, customer, all.participants().getOrDefault(id, Set.of()), Set.of());
        event(id, row.customerId(), scope, "CORRECTED", "原因：" + reason + "\n原客户编号：" + row.customerId() + "\n原负责人编号：" + row.ownerId()
            + "\n原实际时间：" + row.actualAt() + "\n原说明：" + row.description());
        db.write("UPDATE crm_services SET customer_id=?,owner_id=?,actual_at=?,description=? WHERE id=?", customer, owner, date, text, id);
    }
}
