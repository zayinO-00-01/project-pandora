package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import com.projectpandora.api.user.Role;
import com.projectpandora.api.user.UserEntity;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class CrmContracts {
    private static final int MAX_PDF = 1_000_000;
    private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};
    private final CrmStore db;
    private final CrmAccess access;
    private final ContractSms sms;

    CrmContracts(CrmStore db, CrmAccess access, ContractSms sms) {
        this.db = db;
        this.access = access;
        this.sms = sms;
    }

    record StaffRow(long userId, String jobTitle, String responsibilities, String email) {}
    record Staff(long id, String name, Role role, boolean disabled, String department, String jobTitle, String responsibilities, String email, LocalDate hireDate, LocalDate leftOn) {}
    record StaffInput(String jobTitle, String responsibilities, String email) {
        StaffInput(String jobTitle, String responsibilities) { this(jobTitle, responsibilities, null); }
    }
    record Contract(long id, long userId, String title, LocalDate startOn, LocalDate endOn, LocalDate signedOn, String fileName) {}
    record Pdf(String fileName, byte[] pdfData) {}
    record Dates(LocalDate startOn, LocalDate endOn, String reason) {}
    record Recipient(long id) {}
    record ReminderResult(int sent) {}

    List<Staff> staff() {
        var scope = access.requiredPermission(CrmAccess.CONTRACTS);
        var profiles = new HashMap<Long, StaffRow>();
        db.rows(StaffRow.class, "SELECT user_id,job_title,responsibilities,email FROM crm_staff_profiles")
            .forEach(s -> profiles.put(s.userId(), s));
        return scope.users().values().stream().filter(u -> u.getRole() != Role.ADMIN).sorted(Comparator.comparing(UserEntity::getId))
            .map(u -> {
                var custom = profiles.get(u.getId());
                return new Staff(u.getId(), scope.name(u.getId()), u.getRole(), u.isDisabled(),
                    CrmEmploymentProfiles.department(u, scope.users()::get),
                    custom == null ? "" : custom.jobTitle(), custom == null ? "" : custom.responsibilities(),
                    custom == null ? "" : custom.email(), u.getHireDate(), u.getLeftOn());
            }).toList();
    }
    @Transactional
    public void saveStaff(long id, StaffInput input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.CONTRACTS);
        employee(scope, id);
        if(scope.users().get(id).getLeftOn()!=null) throw CrmStore.conflict("离职档案仅供查阅");
        String email=CrmWorkspace.cleanEmail(input.email());
        var job = optional(input.jobTitle(), 64, "岗位");
        var responsibilities = input.responsibilities() == null ? null : optional(input.responsibilities(), 1000, "工作职责");
        if (db.number("SELECT COUNT(*) FROM crm_staff_profiles WHERE user_id=?", id) == 0) {
            db.write("INSERT INTO crm_staff_profiles (user_id,department,job_title,responsibilities,email) VALUES (?,'',?,?,?)",
                id, job, Objects.requireNonNullElse(responsibilities, ""), Objects.requireNonNullElse(email, ""));
        } else {
            db.write("UPDATE crm_staff_profiles SET job_title=?,responsibilities=COALESCE(?,responsibilities),email=COALESCE(?,email) WHERE user_id=?",
                job, responsibilities, email, id);
        }
        db.audit(scope.id(), "STAFF_PROFILE", "user=" + id);
    }
    private void employee(CrmAccess.Scope scope, long id) {
        var user = scope.users().get(id);
        if (user == null || user.getRole() == Role.ADMIN) throw bad("请选择员工");
    }
    List<Contract> list(Long employeeId) {
        var scope = access.requiredPermission(CrmAccess.CONTRACTS);
        if (employeeId == null) return db.rows(Contract.class, "SELECT id,user_id,title,start_on,end_on,signed_on,file_name FROM crm_contracts ORDER BY end_on,id");
        employee(scope, employeeId);
        return db.rows(Contract.class, """
            SELECT id,user_id,title,start_on,end_on,signed_on,file_name FROM crm_contracts WHERE user_id=? ORDER BY end_on,id
            """, employeeId);
    }
    Pdf pdf(long id) {
        access.requiredPermission(CrmAccess.CONTRACTS);
        return db.one(Pdf.class, "SELECT file_name,pdf_data FROM crm_contracts WHERE id=?", id).orElseThrow(CrmStore::missing);
    }
    private static void validateDates(LocalDate start, LocalDate end) {
        if (start == null || end == null || start.getYear() < 2000 || end.getYear() > 2099 || end.isBefore(start))
            throw bad("请填写有效的合同起止日期");
    }
    @Transactional
    public long archive(long userId, String rawTitle, LocalDate start, LocalDate end, MultipartFile file) throws IOException {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.CONTRACTS);
        employee(scope, userId);
        if(scope.users().get(userId).getLeftOn()!=null) throw CrmStore.conflict("离职档案仅供查阅");
        return store(scope.id(), userId, rawTitle, null, start, end, file);
    }

    // Only called from the admin create-account transaction. No access to other contracts.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void onboard(long actor, long userId, String title, LocalDate signedOn, LocalDate start,
                        LocalDate end, MultipartFile file) throws IOException {
        if (signedOn == null || signedOn.getYear() < 2000 || signedOn.isAfter(today()) || end == null || signedOn.isAfter(end))
            throw bad("请核对合同签订日期");
        store(actor, userId, title, signedOn, start, end, file);
    }

    private long store(long actor, long userId, String rawTitle, LocalDate signedOn, LocalDate start,
                       LocalDate end, MultipartFile file) throws IOException {
        var title = required(rawTitle, 120, "合同名称");
        validateDates(start, end);
        if (file.getSize() < 5 || file.getSize() > MAX_PDF) throw bad("请上传不超过 1 MB 的 PDF");
        byte[] contents = file.getBytes();
        if (!Arrays.equals(PDF_MAGIC, Arrays.copyOf(contents, PDF_MAGIC.length))) throw bad("请选择 PDF 文件");
        String filename = required(file.getOriginalFilename(), 180, "文件名");
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".pdf") || filename.matches("(?s).*[\\x00-\\x1F\\\\/].*"))
            throw bad("请选择扩展名为 .pdf 的文件");
        long id = db.insert("""
            INSERT INTO crm_contracts (user_id,title,start_on,end_on,file_name,pdf_data,recorded_by,signed_on) VALUES (?,?,?,?,?,?,?,?)
            """, userId, title, start, end, filename, contents, actor, signedOn);
        db.audit(actor, "CONTRACT_ARCHIVE", "contract=" + id);
        return id;
    }
    @Transactional
    public void updateDates(long id, Dates input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.CONTRACTS);
        var before = db.one(Contract.class, "SELECT id,user_id,title,start_on,end_on,signed_on,file_name FROM crm_contracts WHERE id=?", id)
            .orElseThrow(CrmStore::missing);
        validateDates(input.startOn(), input.endOn());
        if (before.signedOn()!=null && input.endOn().isBefore(before.signedOn())) throw bad("到期日期不能早于签订日期");
        String reason = required(input.reason(), 500, "更改原因");
        if (before.startOn().equals(input.startOn()) && before.endOn().equals(input.endOn())) return;
        db.write("UPDATE crm_contracts SET start_on=?,end_on=? WHERE id=?", input.startOn(), input.endOn(), id);
        db.audit(scope.id(), "CONTRACT_DATES", "contract=" + id + "; " + before.startOn() + "～" + before.endOn()
            + " -> " + input.startOn() + "～" + input.endOn() + "; " + reason);
    }
    @Transactional
    public ReminderResult manualReminders() {
        access.requiredPermission(CrmAccess.CONTRACTS);
        return new ReminderResult(sendReminders());
    }
    @Scheduled(cron = "${pandora.crm.contract-reminders-cron:0 0 9-18 * * *}", zone = ZONE)
    @Transactional
    public void scheduledReminders() {
        sendReminders();
    }
    record Due(long id, LocalDate endOn, String phone) {}
    private int sendReminders() {
        db.number("SELECT id FROM crm_sms_guard WHERE id=1 FOR UPDATE");
        var day=today();
        var due=db.rows(Due.class,"""
            SELECT c.id,c.end_on,u.phone FROM crm_contracts c JOIN users u ON c.user_id=u.id
            WHERE u.disabled=FALSE AND c.end_on IN (?,?) AND u.phone IS NOT NULL
            """,day.plusDays(60),day.plusDays(30));
        int sent=0;
        for(var row:due) {
            int days=(int)java.time.temporal.ChronoUnit.DAYS.between(day,row.endOn());
            if(row.phone().isBlank() || db.number("SELECT COUNT(*) FROM crm_sms_receipts WHERE contract_id=? AND end_on=? AND milestone=?",
                    row.id(),row.endOn(),days)>0) continue;
            String key="contract-"+row.id()+"-"+row.endOn()+"-"+days;
            if(sms.send(key,row.phone(),row.endOn(),days)) {
                db.write("INSERT INTO crm_sms_receipts(contract_id,end_on,milestone) VALUES (?,?,?)",row.id(),row.endOn(),days);
                sent++;
            }
        }
        return sent;
    }
}
