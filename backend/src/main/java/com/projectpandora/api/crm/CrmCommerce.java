package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import com.projectpandora.api.common.ApiException;
import com.projectpandora.api.crm.CrmAccess.Scope;
import com.projectpandora.api.crm.CrmWorkspace.CustomerInput;
import com.projectpandora.api.crm.CrmWorkspace.ServiceRow;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

@Service
class CrmCommerce {
    private static final int CARD_USES = 6;
    private static final String MALL_SOURCE = "mall-export";
    private final CrmStore db;
    private final CrmAccess access;
    private final CrmWorkspace work;

    CrmCommerce(CrmStore db, CrmAccess access, CrmWorkspace work) {
        this.db = db;
        this.access = access;
        this.work = work;
    }

    record Order(long id, String sourceCode, String memberNumber, String externalNumber, long customerId,
                 long ownerId, String product, long totalCents, LocalDate paidOn, long refundedCents, LocalDate lastRefundOn,
                 Long orderAmountCents, String productDescription, LocalDateTime orderedAt, LocalDate membershipExpiresOn, String membershipPlan, long cashbackCents) {
        boolean fullyRefunded() { return paidOn != null && refundedCents > 0 && refundedCents == totalCents; }
        boolean annualCard() { return product.equals("ANNUAL_CARD") && paidOn != null; }
    }
    record CardUse(long id, long serviceId, LocalDateTime usedAt, LocalDateTime reversedAt, String reverseReason) {}
    // Keep the original import key for matching orders; show the channel name in both views.
    private static String channel(String source) {
        return "pandora-phase2-demo".equals(source) || "demo".equals(source) ? "会员商城" : source;
    }
    record OrderView(long id, String source, String number, String product, String status,
                     LocalDate startsOn, LocalDate expiresOn, Integer remaining, boolean usable,
                     boolean mayReverse, List<CardUse> uses, String plan, String benefit, Integer quota,
                     String entitlementStatus, List<String> eligibleKinds, Long paidCents, Long cashbackCents, LocalDateTime orderedAt, String description, boolean canEditCashback) {}
    record Entitlement(long customerId, String customerName, OrderView order) {}
    enum Plan {
        JOY("悦享会员", "主题沙龙、企业参访共享次数", 6, 3, List.of("SALON","VISIT")),
        PREMIUM("尊享会员", "主题沙龙、企业参访共享次数", 12, 6, List.of("SALON", "VISIT")),
        SHOW("演出年卡", "剧场观演", 12, CARD_USES, List.of("SHOW"));
        final String title, benefit;
        final int months, quota;
        final List<String> kinds;
        Plan(String title, String benefit, int months, int quota, List<String> kinds) {
            this.title=title; this.benefit=benefit; this.months=months; this.quota=quota; this.kinds=kinds;
        }
    }
    private Plan plan(Order order) {
        if (order.product().equals("ANNUAL_CARD")) return Plan.SHOW;
        return order.membershipPlan()==null ? null : Plan.valueOf(order.membershipPlan());
    }
    private LocalDate expiry(Order order) {
        if (order.paidOn()==null || order.product().equals("GENERAL")) return null;
        if (order.membershipExpiresOn()!=null) return order.membershipExpiresOn();
        var plan=plan(order);
        return plan==null ? null : order.paidOn().plusMonths(plan.months);
    }
    private String state(Order order, Integer remaining) {
        if (order.paidOn()==null) return "未支付";
        if (order.fullyRefunded()) return "已退款";
        if (plan(order)==null) return "待确认类型";
        if (!today().isBefore(expiry(order))) return "已过期";
        if (remaining==0) return "已用尽";
        return "有效";
    }
    @Transactional
    public OrderView assignPlan(long id, String code) {
        db.lock();
        var scope=access.business();
        if (!scope.founder() && !scope.may(CrmAccess.IMPORT)) throw denied();
        var order=accessibleOrder(scope,id);
        if (!"MEMBERSHIP".equals(order.product()) || order.paidOn()==null || order.fullyRefunded()) throw bad("请选择已支付的会员订单");
        if (!"JOY".equals(code) && !"PREMIUM".equals(code)) throw bad("请选择会员类型");
        if (code.equals(order.membershipPlan())) return orderView(scope,order);
        if (order.membershipPlan()!=null) throw conflict("该订单已确认类型");
        db.write("UPDATE crm_orders SET membership_plan=? WHERE id=?",code,id);
        db.audit(scope.id(),"MEMBER_PLAN","order="+id+"; plan="+code);
        return orderView(scope,accessibleOrder(scope,id));
    }
    @Transactional(readOnly=true)
    public List<Entitlement> entitlements(Set<Long> visibleServiceIds) {
        var scope=access.business();
        var result=new ArrayList<Entitlement>();
        var customers=new HashMap<Long,String>();
        for(var c:work.customers(null)) customers.put(c.id(),c.name());
        for(var o:db.rows(Order.class,"SELECT * FROM crm_orders WHERE product IN ('MEMBERSHIP','ANNUAL_CARD') ORDER BY id DESC")) {
            if (!customers.containsKey(o.customerId())) continue;
            OrderView view;
            if (scope.maySeeOwner(o.ownerId())) view=orderView(scope,o,visibleServiceIds::contains);
            else {
                if (plan(o)==null || o.paidOn()==null) continue;
                view=cardOnlyView(scope,o,unredeemedServices(scope,o.customerId()),remaining(o));
                if (!view.usable() && view.uses().isEmpty()) continue;
            }
            result.add(new Entitlement(o.customerId(),customers.get(o.customerId()),view));
        }
        return result;
    }
    record ImportInput(String csv, Map<String, Long> links, boolean apply) {}
    record ImportRow(int row, String memberKey, String orderNumber, String result, String message) {}
    record ImportResult(boolean committed, boolean ready, boolean alreadyImported, List<ImportRow> rows) {}
    private record Incoming(String source, String member, String number, String product, long total, long refund,
                            LocalDate paidOn, LocalDate refundedOn, CustomerInput customer, long owner,
                            Long orderAmount, String productDescription, LocalDateTime orderedAt, LocalDate membershipExpiresOn, Long cashback) {
        String memberKey() { return source + ":" + member; }
    }
    record CashSummary(String kind, long receipts, long refunds) {}
    record Revenue(String month, long receipts, long refunds, long net, List<CashSummary> byKind) {}
    record Receivable(long id, String customerName, String kind, long receivableCents, long net) {}
    record CashLine(long id, String direction, long amountCents, LocalDate bookedOn, String note) {}
    private record DailyCash(LocalDate bookedOn, long net) {}
    record ShopCash(long id, String source, String orderNumber, String product, String direction, long amountCents, LocalDate bookedOn) {
        ShopCash { source = channel(source); }
    }
    record ReceivableInput(Long amountCents) {}
    record CashInput(String direction, Long amountCents, LocalDate bookedOn, String note, UUID requestId) {}
    private record CashRequest(long serviceId, String direction, long amountCents, LocalDate bookedOn, String note) {}
    record ImportEvent(long id, String detail, LocalDateTime recordedAt) {}

    private static LocalDate date(String text) {
        if (text.isBlank()) return null;
        try { return LocalDate.parse(text); }
        catch (DateTimeParseException e) { throw bad("日期请使用 YYYY-MM-DD"); }
    }
    private static LocalDate bookingDate(LocalDate value) {
        if (value == null || value.getYear() < 2000 || value.isAfter(today())) throw bad("请输入有效日期，不能晚于今天");
        return value;
    }
    private static long cents(String text) {
        if (!text.matches("[0-9]{1,9}(\\.[0-9]{1,2})?")) throw bad("金额请填写最多两位小数的非负数");
        return money(new BigDecimal(text).movePointRight(2).longValueExact());
    }
    private static long money(Long value) {
        if (value == null || value < 0 || value > MAX_CENTS) throw bad("金额超出范围");
        return value;
    }
    private static String identifier(String value, int max) {
        if (value.length() > max || !value.matches("[a-zA-Z0-9_-]+")) throw bad("商城来源、会员编号、订单号只能含字母、数字、下划线或短横线");
        return value.toLowerCase(Locale.ROOT);
    }
    private Incoming parse(List<String> cols, Scope scope) {
        boolean mall = cols.size() >= CrmCsv.MALL_HEADER.size();
        if (!mall && cols.size() != CrmCsv.HEADER.size()) throw bad("订单列数不正确");
        String source = identifier(cols.get(0), 40);
        if (mall != MALL_SOURCE.equals(source)) throw bad("请使用与订单来源相符的导入模板");
        String product = cols.get(3), status = cols.get(4);
        if (!Set.of("MEMBERSHIP", "ANNUAL_CARD", "GENERAL").contains(product)) throw bad("商品类型不正确");
        long total = cents(cols.get(5)), refund = cols.get(6).isEmpty() ? 0 : cents(cols.get(6));
        var paid = date(cols.get(7));
        var refunded = date(cols.get(8));
        boolean appropriate = switch (status) {
            case "UNPAID" -> paid == null && refunded == null && refund == 0 && (!mall || total == 0);
            case "PAID" -> paid != null && refunded == null && refund == 0;
            case "PARTIAL_REFUND" -> paid != null && refunded != null && refund > 0 && refund < total;
            case "REFUNDED" -> paid != null && refunded != null && refund > 0 && refund == total;
            default -> false;
        };
        if (!appropriate || (!mall && total == 0) || (refunded != null && refunded.isBefore(paid)))
            throw bad("请核对订单状态、付款日期、退款日期及金额");
        if (paid != null) bookingDate(paid);
        if (refunded != null) bookingDate(refunded);
        long owner;
        try { owner = Long.parseLong(cols.get(11)); }
        catch (NumberFormatException e) { throw bad("请输入有效的负责人编号"); }
        scope.active(owner);
        Long orderAmount = mall ? cents(cols.get(12)) : null;
        String description = mall ? required(cols.get(13), 500, "商品信息") : null;
        LocalDateTime orderedAt = null;
        if (mall) {
            try { orderedAt = LocalDateTime.parse(cols.get(14)); }
            catch (DateTimeParseException e) { throw bad("请核对下单时间"); }
            bookingDate(orderedAt.toLocalDate());
            if (paid != null && paid.isBefore(orderedAt.toLocalDate())) throw bad("支付日期不能早于下单日期");
        }
        var membershipExpiry = mall && product.equals("MEMBERSHIP") ? date(cols.get(15)) : null;
        if (membershipExpiry != null && paid != null && membershipExpiry.isBefore(paid)) throw bad("会员到期日不能早于支付日期");
        Long cashback = cols.size() > 16 && !cols.get(16).isBlank() ? cents(cols.get(16)) : null;
        if (cashback != null && (cashback > total || (paid == null && cashback != 0)))
            throw bad("合作返现不能超过订单实付金额");
        return new Incoming(source, identifier(cols.get(1), 80), identifier(cols.get(2), 80), product, total, refund, paid,
            refunded, CrmWorkspace.clean(new CustomerInput("PERSON", cols.get(9), "", cols.get(10))), owner,
            orderAmount, description, orderedAt, membershipExpiry, cashback);
    }

    @Transactional
    public ImportResult importOrders(ImportInput input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.IMPORT);
        var records = CrmCsv.read(input.csv());
        var links = input.links() == null ? Map.<String, Long>of() : input.links();
        if (links.size() > 1000 || links.values().stream().anyMatch(v -> v == null || v <= 0)) throw bad("客户关联无效");
        String fingerprint = importFingerprint(input.csv(), links);
        if (db.number("SELECT COUNT(*) FROM crm_import_receipts WHERE actor_id=? AND fingerprint=?", scope.id(), fingerprint) > 0) {
            // Echo only identifiers from the submitter's own CSV. No live customer or order data is read.
            var confirmedRows = new ArrayList<ImportRow>();
            for (var cols : records) {
                String memberKey = identifier(cols.get(0), 40) + ":" + identifier(cols.get(1), 80);
                confirmedRows.add(new ImportRow(confirmedRows.size() + 2, memberKey, identifier(cols.get(2), 80),
                    "SKIPPED", "此批次已由当前账号提交成功"));
            }
            return new ImportResult(input.apply(), true, true, confirmedRows);
        }
        var rows = new ArrayList<ImportRow>();
        var newCustomers = new java.util.HashSet<Long>();
        int index = 1;
        for (var cols : records) {
            index++;
            Incoming order = null;
            try {
                order = parse(cols, scope);
                rows.add(process(index, scope, order, links.get(order.memberKey()), newCustomers, input.apply()));
            } catch (ApiException e) {
                rows.add(new ImportRow(index, order == null ? "" : order.memberKey(),
                    cols.size() > 2 ? optional(cols.get(2).substring(0, Math.min(80, cols.get(2).length())), 80, "订单号") : "",
                    "ERROR", e.getMessage()));
            }
        }
        boolean ready = rows.stream().noneMatch(r -> r.result().equals("ERROR"));
        boolean commit = ready && input.apply();
        if (!commit) TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        else {
            long added = rows.stream().filter(r -> r.result().equals("ADDED")).count();
            long updated = rows.stream().filter(r -> r.result().equals("UPDATED")).count();
            db.write("INSERT INTO crm_import_receipts (actor_id,fingerprint) VALUES (?,?)", scope.id(), fingerprint);
            db.audit(scope.id(), "ORDER_IMPORT", "新增 " + added + " 条，更新 " + updated + " 条，跳过 " + (rows.size() - added - updated) + " 条");
        }
        return new ImportResult(commit, ready, false, rows);
    }

    private static String importFingerprint(String csv, Map<String, Long> links) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] csvHash = digest.digest(csv.getBytes(StandardCharsets.UTF_8));
            digest.update(csvHash);
            for (var entry : new TreeMap<>(links).entrySet()) {
                String key = entry.getKey();
                String mapping = key.length() + ":" + key + ":" + entry.getValue() + ";";
                digest.update(mapping.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
    private ImportRow process(int index, Scope scope, Incoming in, Long link, Set<Long> newCustomers, boolean apply) {
        var old = db.one(Order.class, "SELECT * FROM crm_orders WHERE source_code=? AND external_number=?",
            in.source(), in.number()).orElse(null);
        long previousRefund = old == null ? 0 : old.refundedCents();
        if (old != null) {
            if (!newCustomers.contains(old.customerId()) && !work.canSeeCustomer(scope, old.customerId())) throw missing();
            if (!old.memberNumber().equals(in.member()) || !old.product().equals(in.product())
                || ((in.orderAmount() == null || old.paidOn() != null) && old.totalCents() != in.total())
                || !Objects.equals(old.orderAmountCents(), in.orderAmount()) || old.ownerId() != in.owner()
                || !Objects.equals(old.productDescription(), in.productDescription()) || !Objects.equals(old.orderedAt(), in.orderedAt())
                || (old.paidOn() != null && !old.paidOn().equals(in.paidOn()))
                || (link != null && old.customerId() != link)
                || in.refund() < previousRefund
                || (old.lastRefundOn() != null && (in.refundedOn() == null || in.refundedOn().isBefore(old.lastRefundOn())))
                || (in.refund() == previousRefund && !Objects.equals(old.lastRefundOn(), in.refundedOn())))
                throw conflict("与已导入订单冲突，请核对会员、商品、负责人和历史收退款");
            if (Objects.equals(old.paidOn(), in.paidOn()) && in.refund() == previousRefund
                && (in.cashback() == null || old.cashbackCents() == in.cashback())
                && Objects.equals(old.membershipExpiresOn(), in.membershipExpiresOn()))
                return new ImportRow(index, in.memberKey(), in.number(), "SKIPPED", "相同订单已存在");
        }
        Long customer = db.values(Long.class, "SELECT customer_id FROM crm_shop_members WHERE source_code=? AND member_number=?",
            in.source(), in.member()).stream().findFirst().orElse(null);
        if (customer != null && !newCustomers.contains(customer) && !work.canSeeCustomer(scope, customer)) throw missing();
        if (customer != null && link != null && !customer.equals(link)) throw conflict("会员已关联客户，不能改绑");
        if (customer == null) {
            if (link != null) {
                work.checkCustomer(scope, link);
                var picked = work.customer(link);
                if (!picked.kind().equals("PERSON")) throw bad("商城会员只能关联个人档案");
                customer = link;
            } else {
                var duplicates = work.duplicates(in.customer(), 0);
                if (duplicates.stream().anyMatch(c -> newCustomers.contains(c.id()) || work.canSeeFullContact(scope, c.id())))
                    throw conflict("疑似已有档案，请核对后明确选择已有客户");
                // Preview does not confirm matches that use contact details the operator cannot see.
                if (apply && !duplicates.isEmpty()) throw conflict("暂不能导入，请由创始人核对客户档案");
                customer = work.insertCustomer(in.customer(), in.owner());
                newCustomers.add(customer);
            }
            db.write("INSERT INTO crm_shop_members (source_code,member_number,customer_id) VALUES (?,?,?)",
                in.source(), in.member(), customer);
        }
        long orderId;
        if (old == null) orderId = db.insert("""
            INSERT INTO crm_orders (source_code,member_number,external_number,customer_id,owner_id,product,
            total_cents,paid_on,refunded_cents,last_refund_on,order_amount_cents,product_description,ordered_at,membership_expires_on)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, in.source(), in.member(), in.number(), customer, in.owner(), in.product(), in.total(), in.paidOn(), in.refund(),
            in.refundedOn(), in.orderAmount(), in.productDescription(), in.orderedAt(), in.membershipExpiresOn());
        else {
            orderId = old.id();
            db.write("UPDATE crm_orders SET total_cents=?,paid_on=?,refunded_cents=?,last_refund_on=?,membership_expires_on=? WHERE id=?",
                in.total(), in.paidOn(), in.refund(), in.refundedOn(), in.membershipExpiresOn(), orderId);
        }
        // Mirror V48 for subsequent payments and full refunds. A different paid card still counts.
        if ("ANNUAL_CARD".equals(in.product()) && in.paidOn() != null &&
                (old == null || old.paidOn() == null || old.refundedCents() != in.refund())) {
            boolean purchased = db.number("""
                SELECT COUNT(*) FROM crm_orders WHERE customer_id=? AND product='ANNUAL_CARD'
                  AND paid_on IS NOT NULL AND refunded_cents<total_cents
                """, customer) > 0;
            db.write("UPDATE crm_customers SET annual_purchased=? WHERE id=?", purchased, customer);
        }
        if (in.cashback() != null && (old == null || old.cashbackCents() != in.cashback())) {
            db.write("UPDATE crm_orders SET cashback_cents=? WHERE id=?", in.cashback(), orderId);
            db.audit(scope.id(), "ORDER_CASHBACK", "order=" + orderId + "; cents=" + in.cashback());
        }
        if (in.paidOn() != null && in.total() > 0 && (old == null || old.paidOn() == null))
            entry(scope.id(), null, orderId, "RECEIPT", in.total(), in.paidOn(), "商城订单到账");
        if (in.refund() > previousRefund)
            entry(scope.id(), null, orderId, "REFUND", in.refund() - previousRefund, in.refundedOn(), "商城订单退款");
        return new ImportRow(index, in.memberKey(), in.number(), old == null ? "ADDED" : "UPDATED",
            old == null ? "新增订单" : "更新订单记录");
    }

    List<CrmWorkspace.CustomerView> importMatches(CrmWorkspace.Match match) {
        var scope = access.requiredPermission(CrmAccess.IMPORT);
        String name = optional(match.name(), 120, "客户名称"), phone = optional(match.phone(), 30, "联系电话");
        if (name.isBlank() && CrmWorkspace.phoneKey(phone).length() < 5) throw bad("请填写准确的客户名称或联系电话");
        var matches = new ArrayList<CrmWorkspace.CustomerView>();
        for (var customer : work.matches("PERSON", name, phone, 0)) {
            if (!customer.kind().equals("PERSON") || !work.canSeeCustomer(scope, customer.id())) continue;
            boolean fullContact = work.canSeeFullContact(scope, customer.id());
            if (fullContact || key(customer.name()).equals(key(name)))
                matches.add(CrmWorkspace.customerView(customer, fullContact, false, false));
        }
        return matches;
    }
    List<ImportEvent> imports() {
        var scope = access.requiredPermission(CrmAccess.IMPORT);
        return db.rows(ImportEvent.class,
            "SELECT id,detail,recorded_at FROM crm_audit WHERE event_type='ORDER_IMPORT' AND actor_id=? ORDER BY id DESC LIMIT 50", scope.id());
    }

    @Transactional(readOnly = true)
    public List<OrderView> orders(long customerId) {
        var scope = access.business();
        work.checkCustomer(scope, customerId);
        var outstandingShows = unredeemedServices(scope, customerId);
        var visible = new ArrayList<OrderView>();
        for (var order : db.rows(Order.class, "SELECT * FROM crm_orders WHERE customer_id=? ORDER BY id DESC", customerId)) {
            if (scope.maySeeOwner(order.ownerId())) {
                visible.add(orderView(scope, order));
            } else if (plan(order)!=null && order.paidOn()!=null) {
                var card = cardOnlyView(scope, order, outstandingShows, remaining(order));
                if (card.usable() || !card.uses().isEmpty()) visible.add(card);
            }
        }
        return visible;
    }
    record RosterEntry(long id,String name,int level,Set<String> cards,LocalDate expiresOn,Integer remaining,Integer quota) {}
    @Transactional(readOnly=true)
    public List<RosterEntry> roster() {
        var customers=work.customers(null);
        var visible=new HashSet<Long>();
        customers.forEach(c->visible.add(c.id()));
        var levels=new HashMap<Long,Integer>();
        var best=new HashMap<Long,Order>();
        var cards=new HashMap<Long,Set<String>>();
        for(var o:db.rows(Order.class,"SELECT * FROM crm_orders WHERE product IN ('MEMBERSHIP','ANNUAL_CARD')")) {
            if(!visible.contains(o.customerId()) || !active(o)) continue;
            if(plan(o)==Plan.SHOW) {
                if(remaining(o)>0) cards.computeIfAbsent(o.customerId(),k->new TreeSet<>()).add(benefit(o,Plan.SHOW));
            } else {
                levels.merge(o.customerId(),plan(o)==Plan.PREMIUM ? 3 : 2,Math::max);
                best.merge(o.customerId(),o,(a,b)->Comparator.comparing((Order x)->plan(x)==Plan.PREMIUM)
                    .thenComparing(this::expiry).thenComparingLong(Order::id).compare(a,b)>0?a:b);
            }
        }
        return customers.stream().map(c->{
            var selected=best.get(c.id());
            return new RosterEntry(c.id(),c.name(),levels.getOrDefault(c.id(),1),cards.getOrDefault(c.id(),Set.of()),
                selected==null?null:expiry(selected),selected==null?null:remaining(selected),selected==null?null:plan(selected).quota);
        }).toList();
    }
    record Admission(int level, int required, int available, String reason) {}
    private static String cardType(Order o) {
        return Objects.toString(o.productDescription(),"").contains("音乐") ? "MUSIC" : "THEATRE";
    }
    private static String benefit(Order o, Plan p) {
        return p == Plan.SHOW ? ("MUSIC".equals(cardType(o)) ? "音乐年卡" : "剧场年卡") : p.benefit;
    }
    @Transactional(readOnly=true)
    public Admission preview(long customer, String kind, LocalDate day, int showLevel, String cardType) {
        work.detail(customer);
        return admission(customer,kind,day,showLevel,cardType);
    }
    private Admission admission(long customer,String kind,LocalDate day,Integer showLevel,String card) {
        int required = switch(kind) {
            case "OTHER" -> 1;
            case "SALON","VISIT" -> 2;
            case "BANQUET" -> 3;
            case "SHOW" -> Objects.requireNonNullElse(showLevel,2);
            default -> throw bad("请选择活动类型");
        };
        if (required<1 || required>3) throw bad("等级不正确");
        int level=1, available=0;
        for (var o:db.rows(Order.class,"SELECT * FROM crm_orders WHERE customer_id=? AND product IN ('MEMBERSHIP','ANNUAL_CARD')",customer)) {
            var p=plan(o);
            if (p==null || o.paidOn()==null || o.fullyRefunded() || day.isBefore(o.paidOn()) || !day.isBefore(expiry(o))) continue;
            if (p==Plan.SHOW) {
                if (kind.equals("SHOW") && cardType(o).equals(Objects.requireNonNullElse(card,"THEATRE")))
                    available+=Math.max(0,remaining(o));
            } else level=Math.max(level,p==Plan.PREMIUM ? 3 : 2);
        }
        if ("SHOW".equals(kind)) {
            var profile=work.customer(customer);
            boolean offline=profile.annualPurchased() &&
                db.number("SELECT COUNT(*) FROM crm_orders WHERE customer_id=? AND product='ANNUAL_CARD'",customer)==0;
            if (!offline && available==0)
                return new Admission(level,required,available,"缺少场次对应的有效年卡或次数已用尽");
            Integer annualLevel=profile.annualPurchased()?profile.annualCardLevel():null;
            int showAccessLevel=Objects.requireNonNullElse(annualLevel,level);
            String reason=showAccessLevel<required
                ? (annualLevel==null?"会员等级不足":"年卡等级不足")+"，需 L"+required+" 或以上"
                : "";
            return new Admission(showAccessLevel,required,available,reason);
        }
        String reason=level<required ? "会员等级不足，需 L"+required+" 或以上" : "";
        return new Admission(level,required,available,reason);
    }
    private void verify(ServiceRow row, LocalDate day) {
        var check=admission(row.customerId(),row.kind(),day,row.showLevel(),row.cardType());
        if (!check.reason().isEmpty()) throw bad(check.reason());
    }
    @Transactional
    public CrmWorkspace.ServiceDetail register(Long id, CrmWorkspace.ServiceInput input) {
        var result=work.saveService(id,input);
        verify(work.service(result.service().id()),result.service().scheduledAt().toLocalDate());
        return result;
    }
    @Transactional
    public CrmWorkspace.ServiceDetail changeStatus(long id,CrmWorkspace.ChangeStatus input) {
        var result=work.status(id,input);
        if ("COMPLETED".equals(input.status())) {
            var row=work.service(id);
            verify(row,row.actualAt().toLocalDate());
            if (sharedActivity(row)) deductSharedVisit(row);
        }
        return result;
    }
    @Transactional
    public void correctService(long id,CrmWorkspace.Correction input) {
        db.lock();
        var before=work.service(id);
        work.correct(id,input);
        var row=work.service(id);
        verify(row,row.actualAt().toLocalDate());
        if (sharedActivity(row) && (before.customerId()!=row.customerId() ||
            !before.actualAt().toLocalDate().equals(row.actualAt().toLocalDate()))) {
            int released=db.write("DELETE FROM crm_card_uses WHERE service_id=? AND automatic=TRUE AND reversed_at IS NULL",id);
            if (released>0) deductSharedVisit(row);
        }
    }
    private static boolean sharedActivity(ServiceRow row) {
        return "SALON".equals(row.kind()) || "VISIT".equals(row.kind());
    }

    private void deductSharedVisit(ServiceRow row) {
        var order=db.rows(Order.class,"""
            SELECT * FROM crm_orders WHERE customer_id=? AND product='MEMBERSHIP' AND paid_on IS NOT NULL
            """,row.customerId()).stream()
            .filter(o -> plan(o)!=null && !o.fullyRefunded() && inCardPeriod(o,row) && remaining(o)>0)
            .min(Comparator.comparing(this::expiry).thenComparingLong(Order::id))
            .orElseThrow(() -> conflict("该客户在实际服务日期没有可用的沙龙／参访次数"));
        var actor=access.business().id();
        db.write("INSERT INTO crm_card_uses(order_id,service_id,used_by,used_at,automatic) VALUES(?,?,?,?,TRUE)",
            order.id(),row.id(),actor,now());
        db.audit(actor,"AUTO_MEMBER_USE","service="+row.id()+"; order="+order.id());
    }

    private boolean active(Order order) {
        return order.paidOn() != null && !order.fullyRefunded() && !today().isBefore(order.paidOn())
            && plan(order)!=null && today().isBefore(expiry(order));
    }
    private int remaining(Order order) {
        return plan(order).quota - (int) db.number("SELECT COUNT(*) FROM crm_card_uses WHERE order_id=? AND reversed_at IS NULL", order.id());
    }
    private List<ServiceRow> unredeemedServices(Scope scope, long customerId) {
        return db.rows(ServiceRow.class, """
            SELECT s.* FROM crm_services s
            WHERE s.owner_id=? AND s.customer_id=? AND s.kind IN ('SHOW','SALON','VISIT') AND s.status='COMPLETED'
              AND NOT EXISTS (SELECT 1 FROM crm_card_uses u WHERE u.service_id=s.id)
            """, scope.id(), customerId);
    }
    private boolean inCardPeriod(Order order, ServiceRow show) {
        var date = show.actualAt().toLocalDate();
        return (!show.kind().equals("SHOW") || show.cardType()==null || show.cardType().equals(cardType(order))) && plan(order).kinds.contains(show.kind()) && !date.isBefore(order.paidOn()) && date.isBefore(expiry(order));
    }
    private OrderView cardOnlyView(Scope scope, Order order, List<ServiceRow> outstandingShows, int remaining) {
        // Service ownership allows using the entitlement, while order ownership controls order details.
        var uses = db.rows(CardUse.class, """
            SELECT u.id,u.service_id,u.used_at,u.reversed_at,u.reverse_reason
            FROM crm_card_uses u JOIN crm_services s ON s.id=u.service_id
            WHERE u.order_id=? AND s.owner_id=? ORDER BY u.id DESC
            """, order.id(), scope.id());
        boolean usable = remaining > 0 && active(order) && outstandingShows.stream().anyMatch(s -> inCardPeriod(order, s));
        return new OrderView(order.id(), order.annualCard()?"客户年卡":"客户会员", "卡片 " + order.id(), order.product(),
            order.fullyRefunded() ? "REFUNDED" : "PAID", order.paidOn(), expiry(order),
            remaining, usable, false, uses, plan(order).title, benefit(order,plan(order)), plan(order).quota, state(order,remaining),plan(order).kinds,null,null,null,null,false);
    }
    private OrderView orderView(Scope scope, Order order) {
        return orderView(scope,order,id -> work.canSeeService(scope,id));
    }
    private OrderView orderView(Scope scope, Order order, java.util.function.LongPredicate visible) {
        String status = order.paidOn() == null ? "UNPAID" : order.fullyRefunded() ? "REFUNDED"
            : order.refundedCents() > 0 ? "PARTIAL_REFUND" : "PAID";
        var expiry = expiry(order);
        var plan = plan(order);
        var uses = plan!=null ? db.rows(CardUse.class, """
            SELECT id,service_id,used_at,reversed_at,reverse_reason FROM crm_card_uses WHERE order_id=? ORDER BY id DESC
            """, order.id()).stream().filter(u -> visible.test(u.serviceId())).toList() : List.<CardUse>of();
        Integer remaining = plan!=null && order.paidOn()!=null ? remaining(order) : null;
        return new OrderView(order.id(), channel(order.sourceCode()), order.externalNumber(), order.product(), status, order.paidOn(),
            expiry, remaining, remaining != null && remaining > 0 && active(order), scope.may(CrmAccess.CARD), uses,
            plan==null?null:plan.title,plan==null?null:benefit(order,plan),plan==null?null:plan.quota,
            "GENERAL".equals(order.product())?null:state(order,remaining), plan==null?List.of():plan.kinds, order.paidOn()==null ? null : order.totalCents(),order.cashbackCents(),order.orderedAt(),order.productDescription(), canEditCashback(scope,order) && order.paidOn()!=null && !order.fullyRefunded());
    }
    private Order accessibleOrder(Scope scope, long id) {
        return db.one(Order.class, "SELECT * FROM crm_orders WHERE id=?", id)
            .filter(o -> work.canSeeCustomer(scope, o.customerId()) && scope.maySeeOwner(o.ownerId()))
            .orElseThrow(CrmStore::missing);
    }
    record Cashback(Long cents) {}

    private boolean canEditCashback(Scope scope, Order order) {
        return !"ANNUAL_CARD".equals(order.product()) && (scope.founder() || order.ownerId()==scope.id());
    }

    @Transactional
    public OrderView cashback(long id, Cashback input) {
        db.lock();
        var scope=access.business();
        var order=accessibleOrder(scope,id);
        if (!canEditCashback(scope,order)) throw denied();
        if (input.cents()==null || input.cents()<0 || order.paidOn()==null || order.fullyRefunded()
            || input.cents()>order.totalCents()-order.refundedCents()) {
            throw bad("返现金额须在零与订单净实付金额之间");
        }
        if (input.cents()!=order.cashbackCents()) {
            db.write("UPDATE crm_orders SET cashback_cents=? WHERE id=?",input.cents(),id);
            db.audit(scope.id(),"ORDER_CASHBACK","order="+id+"; previous="+order.cashbackCents()+"; cents="+input.cents());
        }
        return orderView(scope,accessibleOrder(scope,id));
    }

    @Transactional
    public OrderView useCard(long orderId, long serviceId) {
        db.lock();
        var scope = access.business();
        var service = work.ownedService(scope, serviceId);
        var order = db.one(Order.class, "SELECT * FROM crm_orders WHERE id=? AND customer_id=?", orderId, service.customerId())
            .orElseThrow(CrmStore::missing);
        boolean seesOrder = scope.maySeeOwner(order.ownerId());
        if (plan(order)==null || order.paidOn()==null || !plan(order).kinds.contains(service.kind()) || !service.status().equals("COMPLETED")) {
            if (!seesOrder) throw missing();
            throw bad("只可核销该客户已完成且符合权益的服务");
        }
        var previousOrderId = db.values(Long.class, "SELECT order_id FROM crm_card_uses WHERE service_id=?", serviceId)
            .stream().findFirst().orElse(null);
        int remaining = remaining(order);
        boolean available = active(order) && inCardPeriod(order, service) && remaining > 0;
        if (!seesOrder && !Objects.equals(previousOrderId, orderId) && (!available || previousOrderId != null)) throw missing();
        if (!available) throw conflict("权益已过期、已停用、次数不足或服务时间不在有效期");
        if (service.kind().equals("SHOW")) verify(service,service.actualAt().toLocalDate());
        if (previousOrderId != null) throw conflict("该服务已有核销记录");
        db.write("INSERT INTO crm_card_uses (order_id,service_id,used_by,used_at) VALUES (?,?,?,?)",
            orderId, serviceId, scope.id(), now());
        return seesOrder ? orderView(scope, order) : cardOnlyView(scope, order, unredeemedServices(scope, service.customerId()), remaining - 1);
    }
    @Transactional
    public OrderView reverse(long orderId, long useId, String reason) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.CARD);
        var order = accessibleOrder(scope, orderId);
        var use = db.one(CardUse.class, """
            SELECT id,service_id,used_at,reversed_at,reverse_reason FROM crm_card_uses WHERE id=? AND order_id=?
            """, useId, orderId).orElseThrow(CrmStore::missing);
        if (!work.canSeeService(scope, use.serviceId())) throw missing();
        if (use.reversedAt() != null) throw conflict("这笔核销已经撤销");
        db.write("UPDATE crm_card_uses SET reversed_by=?,reversed_at=?,reverse_reason=? WHERE id=?",
            scope.id(), now(), required(reason, 500, "撤销原因"), useId);
        return orderView(scope, order);
    }

    @Transactional(readOnly = true)
    public Revenue revenue(String month) {
        if (!access.capabilities().revenue()) throw denied();
        var range = monthRange(month);
        var totals = db.rows(CashSummary.class, """
            SELECT COALESCE(s.kind,o.product) AS kind,
              SUM(CASE WHEN c.direction='RECEIPT' THEN c.amount_cents ELSE 0 END) AS receipts,
              SUM(CASE WHEN c.direction='REFUND' THEN c.amount_cents ELSE 0 END) AS refunds
            FROM crm_cash c LEFT JOIN crm_services s ON c.service_id=s.id LEFT JOIN crm_orders o ON c.order_id=o.id
            WHERE c.booked_on>=? AND c.booked_on<? GROUP BY COALESCE(s.kind,o.product) ORDER BY kind
            """, range.atDay(1), range.plusMonths(1).atDay(1));
        long receipts = totals.stream().mapToLong(CashSummary::receipts).sum(), refunds = totals.stream().mapToLong(CashSummary::refunds).sum();
        return new Revenue(range.toString(), receipts, refunds, receipts - refunds, totals);
    }
    private static YearMonth monthRange(String month) {
        YearMonth range;
        try { range = month == null || month.isBlank() ? YearMonth.from(today()) : YearMonth.parse(month); }
        catch (DateTimeParseException e) { throw bad("月份格式不正确"); }
        if (range.getYear() < 2000 || range.getYear() > 2099) throw bad("月份超出范围");
        return range;
    }
    List<ShopCash> shopCash(String month) {
        var scope = access.requiredPermission(CrmAccess.FINANCE);
        var range = monthRange(month);
        return db.rows(ShopCash.class, """
            SELECT c.id,o.source_code AS source,o.external_number AS order_number,o.product,c.direction,c.amount_cents,c.booked_on
            FROM crm_cash c JOIN crm_orders o ON c.order_id=o.id
            WHERE c.booked_on>=? AND c.booked_on<? AND (?=TRUE OR EXISTS (
              SELECT 1 FROM crm_customer_visibility v WHERE v.customer_id=o.customer_id AND v.user_id=?
            )) ORDER BY c.booked_on DESC,c.id DESC
            """, range.atDay(1), range.plusMonths(1).atDay(1), scope.founder(), scope.id());
    }
    List<Receivable> receivables() {
        var scope = access.requiredPermission(CrmAccess.FINANCE);
        return db.rows(Receivable.class, """
            SELECT s.id,c.name AS customer_name,s.kind,s.receivable_cents,
               COALESCE((SELECT SUM(CASE WHEN f.direction='RECEIPT' THEN f.amount_cents ELSE -f.amount_cents END)
                 FROM crm_cash f WHERE f.service_id=s.id),0) AS net
            FROM crm_services s JOIN crm_customers c ON c.id=s.customer_id
            WHERE ?=TRUE OR EXISTS (
              SELECT 1 FROM crm_customer_visibility v WHERE v.customer_id=c.id AND v.user_id=?
            ) ORDER BY s.id DESC
            """, scope.founder(), scope.id());
    }
    static boolean hasOutstandingReceivable(CrmStore db, long customerId) {
        return db.number("""
            SELECT COUNT(*) FROM crm_services s WHERE s.customer_id=? AND s.receivable_cents >
              COALESCE((SELECT SUM(CASE WHEN f.direction='RECEIPT' THEN f.amount_cents ELSE -f.amount_cents END)
                FROM crm_cash f WHERE f.service_id=s.id),0)
            """, customerId) > 0;
    }

    List<Long> customersNeedingFinanceHandler() {
        if (!access.business().founder()) throw denied();
        return db.values(Long.class, """
            SELECT DISTINCT s.customer_id FROM crm_services s
            LEFT JOIN (
              SELECT service_id,SUM(CASE WHEN direction='RECEIPT' THEN amount_cents ELSE -amount_cents END) AS net
              FROM crm_cash WHERE service_id IS NOT NULL GROUP BY service_id
            ) f ON f.service_id=s.id
            WHERE s.receivable_cents>COALESCE(f.net,0) AND NOT EXISTS (
              SELECT 1 FROM crm_permissions p JOIN users u ON u.id=p.user_id
              WHERE p.permission_code=? AND u.disabled=FALSE AND u.role<>'ADMIN'
                AND (u.role='FOUNDER' OR EXISTS (
                  SELECT 1 FROM crm_customer_visibility v WHERE v.user_id=u.id AND v.customer_id=s.customer_id
                ))
            ) ORDER BY s.customer_id
            """, CrmAccess.FINANCE);
    }
    List<CashLine> entries(long serviceId) {
        var scope = access.requiredPermission(CrmAccess.FINANCE);
        work.checkCustomer(scope, work.service(serviceId).customerId());
        return db.rows(CashLine.class, """
            SELECT id,direction,amount_cents,booked_on,note FROM crm_cash WHERE service_id=? ORDER BY booked_on DESC,id DESC
            """, serviceId);
    }
    private long net(long serviceId) {
        return db.number("""
            SELECT COALESCE(SUM(CASE WHEN direction='RECEIPT' THEN amount_cents ELSE -amount_cents END),0)
              FROM crm_cash WHERE service_id=?
            """, serviceId);
    }
    @Transactional
    public void receivable(long serviceId, ReceivableInput input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.FINANCE);
        var service = work.service(serviceId);
        work.checkCustomer(scope, service.customerId());
        long amount = money(input.amountCents());
        if (amount < net(serviceId)) throw conflict("应收不能低于当前净实收");
        if (amount != service.receivableCents()) {
            db.write("UPDATE crm_services SET receivable_cents=? WHERE id=?", amount, serviceId);
            db.audit(scope.id(), "RECEIVABLE", "service=" + serviceId + "; " + service.receivableCents() + " -> " + amount);
        }
    }
    @Transactional
    public void cash(long serviceId, CashInput input) {
        db.lock();
        var scope = access.requiredPermission(CrmAccess.FINANCE);
        if (input.requestId() == null) throw bad("缺少流水登记编号，请刷新页面后重试");
        String requestId = input.requestId().toString();
        long amount = money(input.amountCents());
        if (amount == 0) throw bad("请输入大于零的金额");
        var note = required(input.note(), 500, "款项说明");
        String direction = input.direction();
        var previous = db.one(CashRequest.class, """
            SELECT service_id,direction,amount_cents,booked_on,note FROM crm_cash WHERE actor_id=? AND request_id=?
            """, scope.id(), requestId);
        var submitted = new CashRequest(serviceId, direction, amount, input.bookedOn(), note);
        // An exact replay confirms only this account's own submission. It cannot read ledger details.
        if (previous.filter(submitted::equals).isPresent()) return;
        var service = work.service(serviceId);
        work.checkCustomer(scope, service.customerId());
        if (previous.isPresent()) {
            throw conflict("此登记编号已用于另一笔流水，请核对台账");
        }
        var date = bookingDate(input.bookedOn());
        long net = net(serviceId);
        if ("RECEIPT".equals(direction)) {
            if (net + amount > service.receivableCents()) throw conflict("到账不能超过剩余应收");
        } else if ("REFUND".equals(direction)) {
            if (amount > net) throw conflict("退款不能超过当前实收");
            long balance = 0;
            for (var day : db.rows(DailyCash.class, """
                SELECT booked_on, SUM(CASE WHEN direction='RECEIPT' THEN amount_cents ELSE -amount_cents END) AS net
                  FROM crm_cash WHERE service_id=? GROUP BY booked_on ORDER BY booked_on
                """, serviceId)) {
                if (day.bookedOn().isAfter(date) && balance < amount) throw conflict("补录后退款当日或之后某天的日末净实收不足");
                balance += day.net();
            }
        } else throw bad("请选择收款或退款");
        db.write("""
            INSERT INTO crm_cash (service_id,direction,amount_cents,booked_on,actor_id,note,request_id)
            VALUES (?,?,?,?,?,?,?)
            """, serviceId, direction, amount, date, scope.id(), note, requestId);
    }
    private void entry(long actor, Long service, Long order, String direction, long amount, LocalDate date, String note) {
        db.write("""
            INSERT INTO crm_cash (service_id,order_id,direction,amount_cents,booked_on,actor_id,note)
            VALUES (?,?,?,?,?,?,?)
            """, service, order, direction, amount, date, actor, note);
    }
}
