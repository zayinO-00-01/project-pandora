package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

import com.projectpandora.api.business.BusinessController;
import com.projectpandora.api.security.UserPrincipal;
import com.projectpandora.api.task.CreateTaskRequest;
import com.projectpandora.api.task.ReviewRequest;
import com.projectpandora.api.task.TaskApprovalRequest;
import com.projectpandora.api.task.TaskService;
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

    private static final String RECEPTION_SOURCE = "pandora-reception-examples-v1";
    private final TaskService tasks;
    private final CrmStore db;
    private final UserRepository users;
    private final CrmAccess access;
    private final CrmWorkspace work;
    private final CrmCommerce commerce;
    private final CrmContracts contracts;
    private final BusinessController business;
    private final MallService mall;

    CrmDemoSeed(TaskService tasks, CrmStore db, UserRepository users, CrmAccess access, CrmWorkspace work,
                CrmCommerce commerce, CrmContracts contracts, BusinessController business, MallService mall) {
        this.tasks = tasks;
        this.db = db;
        this.users = users;
        this.access = access;
        this.work = work;
        this.commerce = commerce;
        this.contracts = contracts;
        this.business = business;
        this.mall = mall;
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
        return load(input, false);
    }

    @Transactional
    public String load(Accounts input, boolean examples) {
        return load(input,examples,false);
    }
    private static final String BENEFITS="pandora-entitlements-v1";
    @Transactional
    public String load(Accounts input, boolean examples, boolean benefits) {
        db.lock();
        var admin = account(input.admin(), true);
        var ops = account(input.operations(), false);
        var finance = account(input.finance(), false);
        var hr = account(input.hr(), false);
        var staff = List.of(ops, finance, hr);
        if (staff.stream().map(UserEntity::getId).distinct().count() != staff.size())
            throw new IllegalArgumentException("运营、财务和行政须使用三个不同账号");
        boolean seeded = imported(SOURCE);
        if (seeded && (!examples || imported(RECEPTION_SOURCE)) && (!benefits || imported(BENEFITS)))
            return "业务数据已导入，本次新增 0 条。";
        var founders = users.findAll().stream().filter(u -> !u.isDisabled() && u.getRole() == Role.FOUNDER).toList();
        if (founders.size() != 1) throw new IllegalArgumentException("导入演示数据需要一个启用的创始人账号");
        var founder = founders.get(0);

        String result = seeded ? "基础演示数据已存在。" : loadBase(admin, founder, ops, finance, hr, staff);
        if (examples && !imported(RECEPTION_SOURCE)) {
            receptionExamples(founder, staff);
            db.audit(admin.getId(), "DEMO_DATA", RECEPTION_SOURCE);
            result+=" 新增 60 条接待活动、120 条关联任务。";
        }
        if (benefits && !imported(BENEFITS)) {
            entitlementExamples(founder,staff);
            db.audit(admin.getId(),"DEMO_DATA",BENEFITS);
            result+=" 新增会员、年卡、核销、服务跟进、独立活动与积分商城样例。";
        }
        return result;
    }

    private void entitlementExamples(UserEntity founder,List<UserEntity> staff) {
        var ops=staff.get(0);
        var day=today();
        // Mark only the known sample orders. Never infer a plan from a real product title.
        for(int i=1;i<=12;i++) {
            for(String prefix:List.of("order-","card-")) {
                var ids=db.values(Long.class,"""
                    SELECT id FROM crm_orders WHERE source_code=? AND external_number=? AND product='MEMBERSHIP'
                    AND membership_plan IS NULL AND paid_on IS NOT NULL AND refunded_cents<total_cents
                    """,SOURCE,prefix+i);
                String code=i%2==0?"PREMIUM":"JOY";
                for(long id:ids) as(founder,()->commerce.assignPlan(id,code));
            }
        }
        var csv=new StringBuilder(String.join(",",CrmCsv.HEADER)).append('\n');
        for(int i=0;i<9;i++) {
            boolean card=i>=5, expired=i==2 || i==6, refunded=i==4 || i==8;
            String price=card?"600":i==1?"499":"299";
            var paid=day.minusDays(expired?410:45);
            csv.append(String.join(",",SOURCE,"member-"+(i+1),"benefit-"+i,card?"ANNUAL_CARD":"MEMBERSHIP",
                refunded?"REFUNDED":"PAID",price,refunded?price:"0",paid.toString(),refunded?day.minusDays(2).toString():"",
                PEOPLE.get(i),phone(i),ops.getId().toString())).append('\n');
        }
        var batch=as(ops,()->commerce.importOrders(new CrmCommerce.ImportInput(csv.toString(),Map.of(),true)));
        if(!batch.committed() || batch.rows().stream().anyMatch(r->!r.result().equals("ADDED")))
            throw new IllegalStateException("会员样例与现有数据冲突，请核对演示账号与客户权限");
        for(int i=0;i<9;i++) {
            long customer=db.number("SELECT customer_id FROM crm_shop_members WHERE source_code=? AND member_number=?",SOURCE,"member-"+(i+1));
            long id=db.number("SELECT id FROM crm_orders WHERE source_code=? AND external_number=?",SOURCE,"benefit-"+i);
            if(i<4) {
                String code=i==1?"PREMIUM":"JOY";
                as(founder,()->commerce.assignPlan(id,code));
            }
            int uses=switch(i){case 0,1,5->1;case 3->3;case 7->6;default->0;};
            var scene=SCENARIOS.get(i>=5?3:i==1?0:2);
            for(int n=0;n<uses;n++) {
                long sid=service(ops,staff.get(1),customer,scene,day.minusDays(n+2),"COMPLETED");
                as(ops,()->commerce.useCard(id,sid));
            }
            if(i==0 || i==1 || i==5) {
                service(ops,staff.get(1),customer,scene,day.minusDays(1),"COMPLETED");
                long sid=service(ops,staff.get(2),customer,scene,day.plusDays(i+1),"PENDING");
                if(i==1) as(ops,()->{work.confirmArrangement(sid);return null;});
            }
        }
        // One new account with an outstanding receivable, without changing any existing finance grant.
        long handoffCustomer=as(founder,()->work.saveCustomer(null,new CrmWorkspace.CustomerInput("COMPANY",
            "云桥艺术中心","叶知遥",phone(19),"云桥艺术中心","女","活动总监",null,"events@example.org","ACTIVE")).id());
        grantViewers(founder,handoffCustomer,ops);
        long handoff=service(founder,ops,handoffCustomer,SCENARIOS.get(0),day.plusDays(4),"PENDING");
        db.write("UPDATE crm_services SET handover_required=TRUE,receivable_cents=128000 WHERE id=?",handoff);
        db.audit(founder.getId(),"DEMO_HANDOVER","service="+handoff);
        as(founder,()->business.create(new BusinessController.Input(BENEFITS+"-activity","activity","会员体验日复盘",
            "运营交流","整理沙龙反馈、观演到场和下一轮回访安排。",day,staff.stream().map(UserEntity::getId).collect(java.util.stream.Collectors.toSet()))));
        var people=new ArrayList<>(staff);people.add(founder);
        for(var person:people) as(person,()->{
            if(!mall.wallet(null).demo()) throw new IllegalStateException("积分样例限演示服务器使用");
            var address=new MallService.Delivery("公司","接待组","13900000000","北京市海淀区","文化中心一楼前台");
            mall.place(null,new MallService.Checkout(UUID.randomUUID(),1,1,"积分兑换",address));
            var other=mall.place(null,new MallService.Checkout(UUID.randomUUID(),3,1,"微信支付",address));
            var path=other.orders().get(0).id();
            mall.change(null,path,"pay");
            return mall.change(null,path,"refund");
        });
    }

    private boolean imported(String source) {
        return db.number("SELECT COUNT(*) FROM crm_audit WHERE event_type='DEMO_DATA' AND detail=?", source) != 0;
    }

    private String loadBase(UserEntity admin, UserEntity founder, UserEntity ops, UserEntity finance,
                            UserEntity hr, List<UserEntity> staff) {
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
                if (i == 0) as(ops, () -> commerce.reverse(order, used.uses().get(0).id(), "核对后发现实际由同行人使用"));
            }
            var next = SCENARIOS.get(i % SCENARIOS.size());
            service(actor, staff.get((i + 2) % 3), customer, next, day.plusDays(2 + i), "PENDING");
        }
        for (int i = 0; i < COMPANIES.size(); i++) {
            var actor = staff.get(i % 3);
            var partner = staff.get((i + 1) % 3);
            String name = COMPANIES.get(i);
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
                    work.transfer(next, new CrmWorkspace.Transfer(partner.getId(), "由下一班接待同事确认活动安排"));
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
                    scenario.title() + "·" + (date.getMonthValue() + "月" + date.getDayOfMonth() + "日"),
                    "业务活动", scenario.details(), date)));
            }
        }
        seedStaff(staff, hr, day);
        db.audit(admin.getId(), "DEMO_DATA", SOURCE);
        return "已导入业务数据：18 个客户、36 条服务、24 笔订单、9 条独立活动和 3 份合同。";
    }

    private record Plan(String prepare, String followUp, String evidence, int hour) {}
    private static final Map<String,Plan> PLANS = Map.of(
        "VISIT", new Plan("核对来访名单和车辆", "归档参访问题清单", "到访人数、车牌登记结果和讲解人确认记录", 9),
        "BANQUET", new Plan("复核餐忌及座次", "核对晚宴结算单", "最终菜单、桌次图及特殊餐食安排", 18),
        "SALON", new Plan("确认嘉宾发言顺序", "发送沙龙纪要", "主持稿、签到二维码及嘉宾确认记录", 14),
        "SHOW", new Plan("复核座位及取票方式", "登记到场核销结果", "票区、座位号及取票窗口信息", 19),
        "OTHER", new Plan("整理会员权益使用情况", "记录回访意见", "待核实权益、回访渠道和沟通结果", 11)
    );

    private void receptionExamples(UserEntity founder, List<UserEntity> staff) {
        var day = today();
        var zone = java.time.ZoneId.of(ZONE);
        for (int i = 0; i < 60; i++) {
            var actor = staff.get(i % staff.size());
            var partner = staff.get((i + 1) % staff.size());
            var manager = users.findById(Objects.requireNonNull(actor.getManagerId(), "演示员工须有直属上级")).orElseThrow();
            int index = i % PEOPLE.size();
            long customer = db.number("SELECT customer_id FROM crm_shop_members WHERE source_code=? AND member_number=?",
                SOURCE, "member-" + (index + 1));
            var scene = SCENARIOS.get(i % SCENARIOS.size());
            var plan = PLANS.get(scene.kind());
            int batch = i / SCENARIOS.size();
            boolean completed = batch < 3;
            boolean cancelled = batch == 3;
            var date = day.plusDays(batch - 4L);
            var at = date.atTime(plan.hour(), (index % 3) * 15);
            String subject = PEOPLE.get(index) + " · " + scene.title();
            long serviceId = as(actor, () -> work.saveService(null, new CrmWorkspace.ServiceInput(customer,
                scene.kind(), at, subject + "。 " + scene.details(), Set.of(partner.getId()))).service().id());
            if (completed || cancelled) {
                as(actor, () -> work.status(serviceId, new CrmWorkspace.ChangeStatus(
                    completed ? "COMPLETED" : "CANCELLED", completed ? at : null)));
            }
            var start = date.minusDays(2).atStartOfDay(zone).toInstant();
            var due = (date.isBefore(day) ? day : date).plusDays(1).atTime(18,0).atZone(zone).toInstant();
            var preparation = cancelled ? "释放预留资源" : plan.prepare();
            long prep = as(actor, () -> tasks.create(new CreateTaskRequest(preparation + " · " + subject,
                cancelled ? "逐项取消场地及接待预订，记录退款进度。" : scene.details() + "请提交" + plan.evidence() + "。", "high", actor.getId(), due, null, start, null, null))).id();
            as(manager, () -> tasks.review(prep, new TaskApprovalRequest("approved", "接待计划已确认")));
            if (completed || batch == 4 || batch == 5) {
                as(actor, () -> tasks.requestCompletion(prep));
                if (completed) as(manager, () -> tasks.approve(prep, new ReviewRequest("已核对" + plan.evidence() + "。")));
                if (batch == 5) as(manager, () -> tasks.reject(prep, new ReviewRequest("请补充" + plan.evidence() + "。")));
            }
            var follow = cancelled ? "确认改约意向" : plan.followUp();
            long followId = as(founder, () -> tasks.create(new CreateTaskRequest(follow + " · " + subject,
                cancelled ? "客户已取消，联系对方确认两个可选日期，未确认前不要重新预订。" :
                "与接待同事复核现场情况，提交" + plan.evidence() + "，注明遗留事项及跟进人。",
                completed ? "high" : "normal", actor.getId(), due.plusSeconds(86400), null,
                at.atZone(zone).toInstant(), null, null))).id();
            as(actor, () -> work.linkTask(serviceId, prep));
            as(actor, () -> work.linkTask(serviceId, followId));
        }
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
            String name = PEOPLE.get(i);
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
                scene.title() + "。 " + scene.details(), Set.of(participant.getId()))).service().id();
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
        commerce.cash(row.serviceId(), new CrmCommerce.CashInput(direction, amount, row.date(), note, UUID.randomUUID()));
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
                    return contracts.archive(id, "员工劳动合同", end.minusYears(1), end, pdf);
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
