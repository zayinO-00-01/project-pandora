package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

import com.projectpandora.api.business.BusinessController;
import com.projectpandora.api.security.UserPrincipal;
import com.projectpandora.api.user.Role;
import com.projectpandora.api.user.UserEntity;
import com.projectpandora.api.user.UserRepository;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** One-off command for adding a coherent dataset to a demo database. */
@Service
public class CrmDemoSeed {
    private static final String SOURCE = "pandora-phase2-demo";
    private static final String PREFIX = "【二期演示】";
    private static final List<String> PEOPLE = List.of("林初夏", "陈知远", "顾星遥", "苏青禾", "许文溪", "周见山",
        "程以安", "江乐言", "秦向晚", "何念秋", "唐予宁", "罗听澜");
    private static final List<String> COMPANIES = List.of("栖云设计社", "折光文化工作室", "松间研学中心",
        "纸舟创意事务所", "野棠社区中心", "潮生青年空间");
    private static final List<Scenario> SCENARIOS = List.of(
        new Scenario("VISIT", "企业参访", "确认到访名单与接待路线，准备展厅讲解和签到材料。"),
        new Scenario("BANQUET", "晚宴接待", "核对桌次和餐饮需求，预留两份无过敏原餐食。"),
        new Scenario("SALON", "主题沙龙", "准备嘉宾提纲、签到二维码和会后交流资料。"),
        new Scenario("SHOW", "剧场观演", "核对座位和到场时间，安排开演前取票。"),
        new Scenario("OTHER", "会员回访", "回访体验，记录后续活动偏好。"));
    private static final List<String> PRODUCTS = List.of("MEMBERSHIP", "ANNUAL_CARD", "GENERAL");

    private final CrmStore db;
    private final UserRepository users;
    private final CrmAccess access;
    private final CrmWorkspace work;
    private final CrmCommerce commerce;
    private final CrmContracts contracts;
    private final BusinessController business;

    CrmDemoSeed(CrmStore db, UserRepository users, CrmAccess access, CrmWorkspace work,
                CrmCommerce commerce, CrmContracts contracts, BusinessController business) {
        this.db = db;
        this.users = users;
        this.access = access;
        this.work = work;
        this.commerce = commerce;
        this.contracts = contracts;
        this.business = business;
    }

    public record Accounts(String admin, String operations, String finance, String hr) {
        public static Accounts parse(String input) {
            var parts = input.split(",", -1);
            if (parts.length != 4 || Arrays.stream(parts).anyMatch(String::isBlank))
                throw new IllegalArgumentException("请按顺序提供管理员、运营、财务、行政的账号名，以逗号分隔");
            return new Accounts(parts[0].strip(), parts[1].strip(), parts[2].strip(), parts[3].strip());
        }
    }

    private record Scenario(String kind, String title, String details) {}
    private record CashDemo(long serviceId, LocalDate date, int index) {}

    @Transactional
    public String load(Accounts input) {
        db.lock();
        var admin = account(input.admin(), true);
        var ops = account(input.operations(), false);
        var finance = account(input.finance(), false);
        var hr = account(input.hr(), false);
        var staff = List.of(ops, finance, hr);
        if (staff.stream().map(UserEntity::getId).distinct().count() != staff.size())
            throw new IllegalArgumentException("运营、财务和行政须使用三个不同账号");
        if (db.number("SELECT COUNT(*) FROM crm_audit WHERE event_type='DEMO_DATA' AND detail=?", SOURCE) != 0)
            return "二期演示数据已导入，本次新增 0 条。";
        var founders = users.findAll().stream().filter(u -> !u.isDisabled() && u.getRole() == Role.FOUNDER).toList();
        if (founders.size() != 1) throw new IllegalArgumentException("导入演示数据需要一个启用的创始人账号");
        var founder = founders.get(0);

        as(admin, () -> {
            grant(ops, CrmAccess.IMPORT, CrmAccess.CARD, CrmAccess.SERVICE);
            grant(finance, CrmAccess.FINANCE);
            grant(hr, CrmAccess.CONTRACTS);
            return null;
        });
        var day = today();
        var imported = as(ops, () -> commerce.importOrders(new CrmCommerce.ImportInput(orders(day, staff), Map.of(), true)));
        if (!imported.committed() || imported.rows().stream().anyMatch(row -> !"ADDED".equals(row.result())))
            throw new IllegalStateException("演示商城订单未完整写入，请检查订单来源或同名客户：" + imported.rows());

        var cash = new ArrayList<CashDemo>();
        for (int i = 0; i < PEOPLE.size(); i++) {
            var actor = staff.get(i % staff.size());
            String member = "member-" + (i + 1);
            long customer = db.number("SELECT customer_id FROM crm_shop_members WHERE source_code=? AND member_number=?", SOURCE, member);
            grantViewers(founder, customer, actor, staff.get((i + 1) % 3), staff.get((i + 2) % 3));
            var showDay = day.minusDays(3 + i);
            long show = service(actor, staff.get((i + 1) % 3), customer, SCENARIOS.get(3), showDay, "COMPLETED");
            if (i < 6) {
                long order = db.number("SELECT id FROM crm_orders WHERE source_code=? AND external_number=?", SOURCE, "card-" + (i + 1));
                var used = as(actor, () -> commerce.useCard(order, show));
                if (i == 0) as(ops, () -> commerce.reverse(order, used.uses().get(0).id(), "演示撤销：核对后发现实际由同行人使用"));
            }
            var next = SCENARIOS.get(i % SCENARIOS.size());
            service(actor, staff.get((i + 2) % 3), customer, next, day.plusDays(2 + i), "PENDING");
        }
        for (int i = 0; i < COMPANIES.size(); i++) {
            var actor = staff.get(i % 3);
            var partner = staff.get((i + 1) % 3);
            String name = PREFIX + COMPANIES.get(i);
            String contact = PEOPLE.get(i);
            String phone = phone(PEOPLE.size() + i);
            long customer = as(founder, () -> work.saveCustomer(null,
                new CrmWorkspace.CustomerInput("COMPANY", name, contact, phone)).id());
            grantViewers(founder, customer, actor, partner, finance);
            var date = day.withDayOfMonth(1).minusMonths(i / 2);
            if (date.equals(day)) date = day.minusDays(1);
            long done = service(actor, partner, customer, SCENARIOS.get(i % SCENARIOS.size()), date, "COMPLETED");
            cash.add(new CashDemo(done, date, i));
            long next = service(actor, partner, customer, SCENARIOS.get((i + 2) % SCENARIOS.size()),
                i == 1 ? day.minusDays(2) : day.plusDays(i + 2), i == 1 ? "CANCELLED" : "PENDING");
            if (i == 0) {
                as(ops, () -> {
                    work.transfer(next, new CrmWorkspace.Transfer(partner.getId(), "演示交接：由下一班接待同事确认活动安排"));
                    db.values(Long.class, """
                        SELECT id FROM dispatch_tasks WHERE deleted_at IS NULL AND approval_status='approved'
                          AND (created_by=? OR assignee_id=?) ORDER BY id DESC LIMIT 1
                        """, ops.getId(), ops.getId()).stream().findFirst().ifPresent(taskId -> work.linkTask(done, taskId));
                    return null;
                });
            }
        }
        as(finance, () -> {
            cash.forEach(this::cash);
            return null;
        });
        for (int i = 0; i < staff.size(); i++) {
            var actor = staff.get(i);
            for (int j = 0; j < 3; j++) {
                var scenario = SCENARIOS.get((i + j + 1) % SCENARIOS.size());
                var date = day.plusDays(j == 0 ? -3 - i : 2L * j + i);
                String requestId = SOURCE + "-activity-" + i + "-" + j;
                as(actor, () -> business.create(new BusinessController.Input(requestId, "activity",
                    PREFIX + scenario.title() + "·" + (date.getMonthValue() + "月" + date.getDayOfMonth() + "日"),
                    "业务活动", scenario.details(), date)));
            }
        }
        seedStaff(staff, hr, day);
        db.audit(admin.getId(), "DEMO_DATA", SOURCE);
        return "已导入二期演示数据：18 个客户、36 条服务、24 笔订单、9 条独立活动和 3 份合同。";
    }

    private UserEntity account(String name, boolean admin) {
        return users.findByUsername(name).filter(u -> !u.isDisabled() && (u.getRole() == Role.ADMIN) == admin)
            .orElseThrow(() -> new IllegalArgumentException("找不到符合角色且启用的账号：" + name));
    }

    private void grant(UserEntity account, String... permissions) {
        var all = new HashSet<>(access.inspect(account.getId()));
        all.addAll(List.of(permissions));
        access.grant(account.getId(), all);
    }

    private void grantViewers(UserEntity founder, long customer, UserEntity... viewers) {
        as(founder, () -> {
            for (var viewer : viewers) {
                if (viewer.getRole() != Role.FOUNDER) work.setViewer(customer, viewer.getId(), true);
            }
            return null;
        });
    }

    private static <T> T as(UserEntity actor, Supplier<T> operation) {
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        var principal = new UserPrincipal(actor.getId(), actor.getUsername(), actor.getRole(), actor.getManagerId());
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        try {
            return operation.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private static String orders(LocalDate day, List<UserEntity> staff) {
        var csv = new StringBuilder(String.join(",", CrmCsv.HEADER)).append('\n');
        var states = List.of("UNPAID", "PAID", "PARTIAL_REFUND", "REFUNDED");
        for (int i = 0; i < PEOPLE.size(); i++) {
            String member = "member-" + (i + 1);
            String owner = staff.get(i % 3).getId().toString();
            String name = PREFIX + PEOPLE.get(i);
            int amount = 199 + 30 * i;
            int state = i % states.size();
            var paid = day.minusDays(7 + 18L * (i % 4));
            csv.append(String.join(",", SOURCE, member, "order-" + (i + 1), PRODUCTS.get(i % 3), states.get(state),
                Integer.toString(amount), state == 3 ? Integer.toString(amount) : state == 2 ? "50" : "0",
                state == 0 ? "" : paid.toString(), state >= 2 ? paid.plusDays(4).toString() : "", name, phone(i), owner)).append('\n');
            var membershipPaid = i == 6 ? day : day.minusDays(40 + i);
            csv.append(String.join(",", SOURCE, member, "card-" + (i + 1), i < 6 ? "ANNUAL_CARD" : "MEMBERSHIP",
                "PAID", i < 6 ? "600" : "299", "0", membershipPaid.toString(), "", name, phone(i), owner)).append('\n');
        }
        return csv.toString();
    }

    private static String phone(int index) {
        // North American fictional-use range 555-0100 through 555-0199.
        return String.format(Locale.ROOT, "+1 202 555 %04d", 100 + index);
    }

    private long service(UserEntity actor, UserEntity participant, long customer, Scenario scene, LocalDate date, String status) {
        return as(actor, () -> {
            var at = date.atTime(14, 0);
            long id = work.saveService(null, new CrmWorkspace.ServiceInput(customer, scene.kind(), at,
                PREFIX + scene.title() + "。 " + scene.details(), Set.of(participant.getId()))).service().id();
            if (!"PENDING".equals(status)) {
                var actual = at.isAfter(now()) ? now() : at;
                work.status(id, new CrmWorkspace.ChangeStatus(status, actual));
            }
            work.addNote(id, switch (status) {
                case "COMPLETED" -> "已整理反馈，并发出回访资料。";
                case "CANCELLED" -> "客户调整行程，待确认新的活动时间。";
                default -> "已确认对接人，活动前一天再次核对名单。";
            });
            return id;
        });
    }

    private void cash(CashDemo row) {
        long amount = 240_000 + row.index() * 45_000L;
        commerce.receivable(row.serviceId(), new CrmCommerce.ReceivableInput(amount));
        switch (row.index() % 3) {
            case 1 -> book(row, "RECEIPT", amount, "线下全额到账");
            case 2 -> {
                book(row, "RECEIPT", amount, "线下到账");
                book(row, "REFUND", 30_000, "人数调整后退还部分款项");
            }
            default -> { } // Receivable with no payment yet.
        }
    }

    private void book(CashDemo row, String direction, long amount, String note) {
        commerce.cash(row.serviceId(), new CrmCommerce.CashInput(direction, amount, row.date(), PREFIX + note, UUID.randomUUID()));
    }

    private void seedStaff(List<UserEntity> staff, UserEntity hr, LocalDate day) {
        var jobs = List.of(new CrmContracts.StaffInput("客户运营", "跟进客户需求，登记服务并整理回访记录。"),
            new CrmContracts.StaffInput("财务登记", "核对订单到账、线下收款及退款，整理月度台账。"),
            new CrmContracts.StaffInput("人事行政", "维护岗位职责与合同，跟进续签和活动协调。"));
        var pdf = new DemoPdf();
        for (int i = 0; i < staff.size(); i++) {
            long id = staff.get(i).getId();
            var job = jobs.get(i);
            var end = day.plusDays(List.of(14, 180, -10).get(i));
            as(hr, () -> {
                if (db.number("SELECT COUNT(*) FROM crm_staff_profiles WHERE user_id=?", id) == 0) contracts.saveStaff(id, job);
                try {
                    return contracts.archive(id, PREFIX + "员工合同样本", end.minusYears(1), end, pdf);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    private static final class DemoPdf implements MultipartFile {
        private final byte[] bytes = pdf();
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return "pandora-demo-contract.pdf"; }
        @Override public String getContentType() { return "application/pdf"; }
        @Override public boolean isEmpty() { return false; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), bytes); }

        private static byte[] pdf() {
            String contents = "BT /F1 18 Tf 55 730 Td (PANDORA - SAMPLE CONTRACT) Tj "
                + "0 -35 Td /F1 11 Tf (Fictional training data. No legal effect.) Tj ET\n";
            var objects = List.of("<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
                "<< /Length " + contents.length() + " >>\nstream\n" + contents + "endstream");
            var data = new StringBuilder("%PDF-1.4\n");
            var offsets = new ArrayList<Integer>();
            for (int i = 0; i < objects.size(); i++) {
                offsets.add(data.length());
                data.append(i + 1).append(" 0 obj\n").append(objects.get(i)).append("\nendobj\n");
            }
            int xref = data.length();
            data.append("xref\n0 ").append(objects.size() + 1).append("\n0000000000 65535 f \n");
            offsets.forEach(offset -> data.append(String.format(Locale.ROOT, "%010d 00000 n \n", offset)));
            data.append("trailer\n<< /Size ").append(objects.size() + 1)
                .append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            return data.toString().getBytes(US_ASCII);
        }
    }
}
