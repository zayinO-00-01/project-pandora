package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.*;
import com.projectpandora.api.crm.CrmCommerce.Order;
import com.projectpandora.api.crm.CrmAccess.Scope;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/mall/records")
class FulfillmentController {
    private final CrmStore db;
    private final CrmAccess access;
    private final CrmWorkspace work;

    FulfillmentController(CrmStore db, CrmAccess access, CrmWorkspace work) {
        this.db=db;
        this.access=access;
        this.work=work;
    }

    record Entry(long orderId,String stage,String actor,LocalDateTime happened,String detail,String reference,
                 String address,String phone,String memo,long discount,long deduction,int units,long reversed) {}
    record Draw(long serviceId,int roundNo,String outcome) {}
    record Summary(List<Entry> entries,List<Draw> draws,long visits,long misses,long saved,long availableCashbackCents,List<Long> assigned) {}
    record ExportRow(List<String> cells,List<String> missing,List<String> reimport) {}

    private Order order(Scope s,long id) {
        return db.one(Order.class,"SELECT * FROM crm_orders WHERE id=? AND product='GENERAL'",id)
            .filter(o->s.founder() || o.ownerId()==s.id()).orElseThrow(CrmStore::missing);
    }

    private List<Entry> entries(Scope s,long customer) {
        return db.rows(Entry.class,"""
            SELECT f.* FROM crm_fulfillment f JOIN crm_orders o ON o.id=f.order_id
            WHERE o.customer_id=? AND (o.owner_id=? OR ?=1) ORDER BY f.happened
            """,customer,s.id(),s.founder()?1:0);
    }

    private long visits(long customer,LocalDateTime at) {
        return db.number("SELECT COUNT(*) FROM crm_services WHERE customer_id=? AND status='COMPLETED' AND actual_at<=?",customer,at);
    }
    private long misses(long customer,LocalDateTime at) {
        return db.number("""
            SELECT COUNT(*) FROM crm_draws d JOIN crm_services s ON s.id=d.service_id
            WHERE s.customer_id=? AND s.status='COMPLETED' AND d.outcome='未中奖' AND s.actual_at<=?
            """,customer,at);
    }
    private long saved(long customer,LocalDateTime at,LocalDate start) {
        return db.number("""
            SELECT COALESCE(SUM(f.discount-CASE WHEN f.reversed_on<=? THEN f.reversed ELSE 0 END),0) FROM crm_fulfillment f JOIN crm_orders o ON o.id=f.order_id
            WHERE o.customer_id=? AND f.stage='核对' AND o.paid_on>=? AND f.happened<=?
              AND (o.refunded_cents=0 OR o.refunded_cents<o.total_cents OR o.last_refund_on>?)
            """,at.toLocalDate(),customer,start,at,at.toLocalDate());
    }
    private Order membership(long customer,LocalDate day) {
        return db.rows(Order.class,"""
            SELECT * FROM crm_orders WHERE customer_id=? AND product='MEMBERSHIP' AND paid_on<=?
            AND membership_plan IS NOT NULL ORDER BY CASE WHEN membership_plan='PREMIUM' THEN 0 ELSE 1 END,paid_on DESC,id DESC
            """,customer,day).stream().filter(o->(!o.fullyRefunded() || (o.lastRefundOn()!=null && o.lastRefundOn().isAfter(day)))
                && day.isBefore(expiry(o))).findFirst().orElse(null);
    }
    private LocalDate expiry(Order o) {
        return o.membershipExpiresOn()!=null?o.membershipExpiresOn():o.paidOn().plusMonths("JOY".equals(o.membershipPlan())?6:12);
    }

    @GetMapping("/{customer}")
    @Transactional(readOnly=true)
    public Summary list(@PathVariable long customer) {
        var s=access.business();
        work.checkCustomer(s,customer);
        var draws=db.rows(Draw.class,"""
            SELECT d.* FROM crm_draws d JOIN crm_services s ON s.id=d.service_id
            WHERE s.customer_id=? AND (s.owner_id=? OR ?=1) ORDER BY d.round_no
            """,customer,s.id(),s.founder()?1:0);
        var m=membership(customer,today());
        return new Summary(entries(s,customer),draws,visits(customer,now()),misses(customer,now()),
            m==null?0:saved(customer,now(),m.paidOn()),
            wallet(customer,today(),0).available(),
            db.values(Long.class,"SELECT id FROM crm_orders WHERE customer_id=? AND product='GENERAL' AND (owner_id=? OR ?=1)",
                customer,s.id(),s.founder()?1:0));
    }

    @PostMapping("/draw")
    @Transactional
    public Draw draw(@RequestBody Draw input) {
        db.lock();
        var s=access.business();
        var row=work.service(input.serviceId());
        if(!s.founder() && row.ownerId()!=s.id()) throw denied();
        if(!work.canSeeService(s,row.id())) throw missing();
        if(!"COMPLETED".equals(row.status()) || input.roundNo()<1 || input.roundNo()>999 ||
            input.outcome()==null || !Set.of("无抽奖","待开奖","中奖","未中奖").contains(input.outcome()))
            throw bad("请核对已完成活动、轮次和结果");
        db.write("DELETE FROM crm_draws WHERE service_id=? AND round_no=?",row.id(),input.roundNo());
        if(input.outcome().equals("无抽奖") && db.number("SELECT COUNT(*) FROM crm_draws WHERE service_id=?",row.id())>0)
            throw bad("此活动已有其他抽奖轮次");
        db.write("DELETE FROM crm_draws WHERE service_id=? AND outcome='无抽奖'",row.id());
        db.write("INSERT INTO crm_draws(service_id,round_no,outcome,actor_id) VALUES(?,?,?,?)",
            row.id(),input.roundNo(),input.outcome(),s.id());
        db.audit(s.id(),"DRAW_RESULT",row.id()+"/"+input.roundNo()+"/"+input.outcome());
        return input;
    }

    @PostMapping("/step")
    @Transactional
    public Entry step(@RequestBody Entry in) {
        db.lock();
        var s=access.business();
        var o=order(s,in.orderId());
        work.checkCustomer(s,o.customerId());
        if(o.paidOn()==null || o.fullyRefunded()) throw bad("仅处理已支付且未全额退款订单");
        var history=db.rows(Entry.class,"SELECT * FROM crm_fulfillment WHERE order_id=? ORDER BY happened DESC",o.id());
        var stages=List.of("核对","领货","寄件","签收");
        if(history.size()>=4 || !stages.get(history.size()).equals(in.stage())) throw bad("订单状态已变化，请刷新");
        var at=in.happened();
        if(at==null || at.isAfter(now()) || at.toLocalDate().isBefore(o.paidOn()) ||
           (o.orderedAt()!=null && at.isBefore(o.orderedAt())) ||
           (!history.isEmpty() && at.isBefore(history.get(0).happened()))) throw bad("请按实际发生顺序填写时间");
        String detail=required(in.detail(),100,"登记内容"),ref="",phone="",address="",memo="";
        long discount=0,deduction=0;
        int units=0;
        switch(in.stage()) {
            case "核对" -> {
                ref=required(in.reference(),100,"支付流水");
                phone=required(in.phone(),11,"手机号");
                if(!phone.matches("1[0-9]{10}")) throw bad("请填写收货人手机号");
                address=required(in.address(),300,"收货地址");
                memo=required(in.memo(),300,"会员备注");
                discount=in.discount();
                deduction=in.deduction();
                if(!at.toLocalDate().equals(o.paidOn())) throw bad("支付时间须与订单支付日期一致");
                if(o.orderAmountCents()==null || discount<0 || deduction<0 || discount>MAX_CENTS || deduction>MAX_CENTS ||
                   o.totalCents()+discount+deduction!=o.orderAmountCents()) throw bad("请核对原订单金额、会员优惠、返现抵扣与实付");
                if(deduction>0) deduct(o,deduction);
                if(discount>0 && membership(o.customerId(),o.paidOn())==null) throw bad("请先核对付款时的会员资格");
            }
            case "领货" -> {
                units=in.units();
                if(units<1) throw bad("请填写实领数量");
            }
            case "寄件" -> {
                ref=required(in.reference(),100,"快递单号");
                if(!ref.matches("[a-zA-Z0-9-]{5,100}")) throw bad("请核对快递单号");
            }
        }
        String actor=s.name(s.id());
        db.write("""
            INSERT INTO crm_fulfillment(order_id,stage,actor,happened,detail,reference,address,phone,memo,discount,deduction,units)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
            """,o.id(),in.stage(),actor,at,detail,ref,address,phone,memo,discount,deduction,units);
        db.audit(s.id(),"SHOP_STEP",o.id()+"/"+in.stage());
        return new Entry(o.id(),in.stage(),actor,at,detail,ref,address,phone,memo,discount,deduction,units,0);
    }

    record Allocation(long sourceOrder, long targetOrder, long cents, long totalCents, long refundedCents) {}
    record Wallet(Map<Long,Long> sources, long available) {}

    // Refunds return the original allocation. Round once per target, not once per source.
    private long retained(long amount, long paid, long refunded) {
        if (refunded==0) return amount;
        return amount - BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(refunded))
            .divide(BigDecimal.valueOf(paid),0,java.math.RoundingMode.DOWN).longValueExact();
    }
    private Wallet wallet(long customer, LocalDate through, long exclude) {
        var credits=new LinkedHashMap<Long,Long>();
        for(var o:db.rows(Order.class,"""
            SELECT * FROM crm_orders WHERE customer_id=? AND paid_on<=? AND id<>? AND cashback_cents>0
            ORDER BY paid_on,id
            """,customer,through,exclude)) {
            credits.put(o.id(),retained(o.cashbackCents(),o.totalCents(),o.refundedCents()));
        }
        long target=0, running=0;
        for(var a:db.rows(Allocation.class,"""
            SELECT a.source_order,a.target_order,a.cents,o.total_cents,o.refunded_cents
            FROM crm_cashback_allocations a JOIN crm_orders o ON o.id=a.target_order
            WHERE o.customer_id=? ORDER BY a.target_order,a.source_order
            """,customer)) {
            if(target!=a.targetOrder()) { running=0; target=a.targetOrder(); }
            long used=retained(running+a.cents(),a.totalCents(),a.refundedCents())
                    -retained(running,a.totalCents(),a.refundedCents());
            running+=a.cents();
            credits.merge(a.sourceOrder(),-used,Long::sum);
        }
        // Refunded or corrected sources can leave debt; never spend through it.
        return new Wallet(credits,Math.max(0,credits.values().stream().mapToLong(Long::longValue).sum()));
    }
    private void deduct(Order order,long amount) {
        var wallet=wallet(order.customerId(),order.paidOn(),order.id());
        if(wallet.available()<amount) throw bad("可用返现不足，请核对来源订单及退款记录");
        for(var source:wallet.sources().entrySet()) {
            long part=Math.min(source.getValue(),amount);
            if(part<=0) continue;
            db.write("INSERT INTO crm_cashback_allocations(source_order,target_order,cents) VALUES(?,?,?)",
                source.getKey(),order.id(),part);
            amount-=part;
            if(amount==0) break;
        }
    }

    record Reversal(long orderId,long cents) {}

    @PostMapping("/reversal")
    @Transactional
    public Reversal reverse(@RequestBody Reversal change) {
        db.lock();
        var scope=access.business();
        var o=order(scope,change.orderId());
        work.checkCustomer(scope,o.customerId());
        if(o.refundedCents()<=0 || o.fullyRefunded() || change.cents()<0 || db.write("""
            UPDATE crm_fulfillment SET reversed=?,reversed_on=? WHERE order_id=? AND stage='核对' AND discount>=?
            """,change.cents(),o.lastRefundOn(),o.id(),change.cents())!=1) throw bad("请核对部分退款订单及累计冲回优惠");
        db.audit(scope.id(),"SHOP_REVERSAL",o.id()+"/"+change.cents());
        return change;
    }

    private String yuan(long cents) {return BigDecimal.valueOf(cents,2).toPlainString();}

    @GetMapping("/export")
    @Transactional(readOnly=true)
    public List<ExportRow> export() {
        if(!access.business().founder()) throw denied();
        List<ExportRow> rows=new ArrayList<>();
        int seq=0;
        for(var o:db.rows(Order.class,"SELECT * FROM crm_orders WHERE product='GENERAL' ORDER BY id DESC")) {
            var steps=new HashMap<String,Entry>();
            for(var e:db.rows(Entry.class,"SELECT * FROM crm_fulfillment WHERE order_id=?",o.id())) steps.put(e.stage(),e);
            var p=steps.get("核对");
            var ship=steps.get("寄件");
            var m=o.paidOn()==null?null:membership(o.customerId(),o.paidOn());
            String state=o.fullyRefunded()?"已退款":steps.containsKey("签收")?"已签收":ship!=null?"已寄出":
                steps.containsKey("领货")?"待寄件":o.paidOn()==null?"待付款":"待领货";
            var cells=new ArrayList<>(List.of("",work.customer(o.customerId()).name(),m==null?"非会员":expiry(m).toString(),
                p==null?"":p.memo(),p==null?"":yuan(m==null?0:saved(o.customerId(),p.happened(),m.paidOn())),
                p==null?"":""+visits(o.customerId(),p.happened()),p==null?"":""+misses(o.customerId(),p.happened()),
                o.externalNumber(),p==null?"":p.detail(),p==null?"":p.phone(),p==null?"":p.address(),p==null?"":p.reference(),
                ship==null?"":ship.detail(),ship==null?"":ship.reference(),Objects.toString(o.productDescription(),""),
                o.orderAmountCents()==null?"":yuan(o.orderAmountCents()),o.paidOn()==null?"":yuan(o.totalCents()),state,
                Objects.toString(o.orderedAt(),"").replace('T',' '),o.paidOn()==null?"未支付":o.fullyRefunded()?"已退款":o.refundedCents()>0?"部分退款":"已支付"));
            var missing=new ArrayList<String>();
            if(m==null && o.paidOn()!=null && db.number("""
                SELECT COUNT(*) FROM crm_orders WHERE customer_id=? AND product='MEMBERSHIP'
                AND paid_on<=? AND membership_plan IS NULL AND total_cents>refunded_cents
                """,o.customerId(),o.paidOn())>0) cells.set(2,"");
            for(int i=1;i<20;i++) if(cells.get(i).isBlank()) missing.add(""+(char)('A'+i));
            if(missing.isEmpty()) cells.set(0,""+(++seq));
            var reimport=List.of(o.externalNumber(),o.memberNumber(),Long.toString(o.ownerId()),
                Objects.toString(o.paidOn(),""),Objects.toString(o.lastRefundOn(),""),yuan(o.refundedCents()));
            rows.add(new ExportRow(cells,missing,reimport));
        }
        return rows;
    }
}