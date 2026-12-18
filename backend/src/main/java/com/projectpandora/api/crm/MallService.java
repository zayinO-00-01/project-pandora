package com.projectpandora.api.crm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpandora.api.security.AccessService;
import com.projectpandora.api.user.Role;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.projectpandora.api.crm.CrmStore.*;

@Service
@Transactional
class MallService {
    record Gift(int id,String name,String category,int price,int points,int mixed,int cash,int stock) {}
    record Delivery(String kind,String name,String phone,String region,String street) {}
    record AddressChange(Long revision,List<Delivery> addresses) {}
    record Checkout(UUID requestId,int productId,
                    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using=com.projectpandora.api.task.ProgressRequest.StrictIntegerDeserializer.class)
                    Integer count,String method,Delivery delivery) {}
    record Credit(UUID requestId,int yuan) {}
    record Entry(String title,int delta,int held,int yuan,LocalDateTime createdAt) {}
    record Account(String key,long actor,String buyer) {}
    record Order(String id,String requestId,String accountKey,int productId,int quantity,String buyer,String gift,int total,int cash,int points,
                 String delivery,String method,String orderState,LocalDateTime createdAt,LocalDateTime expiresAt,
                 LocalDateTime paidAt,LocalDateTime refundedAt) {}
    record Sale(String id,String requestId,String buyer,String gift,int count,int total,int cash,int points,Delivery delivery,
                String method,String state,String time,String paid,String refunded) {}
    record Wallet(long available,long frozen,long earned,long revision,List<Delivery> addresses,List<Gift> gifts,
                  List<Sale> orders,List<Entry> ledger,boolean demo) {}

    private final CrmStore db;
    private final AccessService access;
    private final ObjectMapper json;
    private final boolean demo;

    MallService(CrmStore db, AccessService access, ObjectMapper json, @Value("${pandora.mall.demo:false}") boolean demo) {
        this.db=db; this.access=access; this.json=json; this.demo=demo;
    }

    // One queue for all wallets: shared stock and ledger changes must commit together.
    private void lock() { db.number("SELECT id FROM mall_guard WHERE id=1 FOR UPDATE"); }

    private Account open(Long customerId) {
        lock();
        var me=access.assertBusiness();
        if(customerId!=null && me.getRole()!=Role.FOUNDER) throw denied();
        var key=customerId==null ? "user:"+me.getId() : "customer:"+customerId;
        var buyer=customerId==null ? db.values(String.class,"SELECT COALESCE(NULLIF(display_name,''),username) FROM users WHERE id=?",me.getId()) :
            db.values(String.class,"SELECT name FROM crm_customers WHERE id=?",customerId);
        if(buyer.isEmpty()) throw missing();
        expireDue();
        if(db.number("SELECT COUNT(*) FROM mall_accounts WHERE account_key=?",key)==0) {
            db.write("INSERT INTO mall_accounts(account_key,addresses) VALUES (?, '[]')",key);
            if(demo) entry(key,"opening","初始积分",12600,0,0);
        }
        return new Account(key,me.getId(),buyer.get(0));
    }

    private void entry(String key,String event,String title,int delta,int held,int yuan) {
        db.write("INSERT INTO mall_ledger(account_key,event_key,title,delta,held,yuan,created_at) VALUES (?,?,?,?,?,?,?)",
            key,event,title,delta,held,yuan,now());
    }
    private String encode(Object value) {
        try {return json.writeValueAsString(value);} catch(JsonProcessingException e){throw new IllegalStateException(e);}
    }
    private <T> T decode(String text,Class<T> type) {
        try {return json.readValue(text,type);} catch(JsonProcessingException e){throw new IllegalStateException(e);}
    }
    private Delivery validate(Delivery d) {
        if(d==null || !("公司".equals(d.kind()) || "家庭".equals(d.kind()))) throw bad("请填写收货地址");
        if(d.phone()==null || !d.phone().matches("1[3-9][0-9]{9}")) throw bad("请填写 11 位手机号");
        return new Delivery(d.kind(),required(d.name(),40,"收货人"),d.phone(),required(d.region(),80,"地区"),required(d.street(),160,"详细地址"));
    }
    private List<Delivery> addresses(String key) {
        var text=db.values(String.class,"SELECT addresses FROM mall_accounts WHERE account_key=?",key).get(0);
        return Arrays.asList(decode(text,Delivery[].class));
    }
    public List<Delivery> addresses(Long customerId) { return addresses(open(customerId).key()); }
    public Wallet addresses(Long customerId,AddressChange change) {
        var account=open(customerId);
        if(change.revision()==null || change.addresses()==null || change.addresses().size()>20) throw bad("最多保存 20 个收货地址");
        var values=change.addresses().stream().map(this::validate).distinct().toList();
        if(db.write("UPDATE mall_accounts SET addresses=?, revision=revision+1 WHERE account_key=? AND revision=?",
            encode(values),account.key(),change.revision())!=1) throw conflict("地址已在其他设备更新，请刷新后重试");
        return snapshot(account.key());
    }
    private static String time(LocalDateTime date) {return date==null ? "" : date.toString();}
    private Sale sale(Order o) {
        return new Sale(o.id(),o.requestId(),o.buyer(),o.gift(),o.quantity(),o.total(),o.cash(),o.points(),
            o.delivery()==null ? null : decode(o.delivery(),Delivery.class),o.method(),o.orderState(),time(o.createdAt()),time(o.paidAt()),time(o.refundedAt()));
    }
    public List<Sale> export() {
        lock();
        var me=access.assertBusiness();
        if(me.getRole()!=Role.FOUNDER) throw denied();
        expireDue();
        return db.rows(Order.class,"SELECT * FROM mall_orders WHERE actor_id=? ORDER BY seq DESC",me.getId()).stream().map(this::sale).toList();
    }
    private long available(String key) {
        return db.number("SELECT COALESCE(SUM(delta),0) FROM mall_ledger WHERE account_key=?",key);
    }
    public Wallet wallet(Long customerId) { return snapshot(open(customerId).key()); }
    private Wallet snapshot(String key) {
        var ledger=db.rows(Entry.class,"SELECT * FROM mall_ledger WHERE account_key=? ORDER BY id DESC",key);
        var orders=db.rows(Order.class,"SELECT * FROM mall_orders WHERE account_key=? ORDER BY seq DESC",key);
        var earned=db.number("SELECT COALESCE(SUM(delta),0) FROM mall_ledger WHERE account_key=? AND (event_key='opening' OR event_key LIKE 'credit:%')",key);
        return new Wallet(available(key),ledger.stream().mapToLong(Entry::held).sum(),earned,
            db.number("SELECT revision FROM mall_accounts WHERE account_key=?",key),addresses(key),
            db.rows(Gift.class,"SELECT * FROM mall_products ORDER BY id"),orders.stream().map(this::sale).toList(),ledger,demo);
    }
    public Wallet credit(Long customerId,Credit input) {
        var account=open(customerId);
        if(!demo || access.currentUser().getRole()!=Role.FOUNDER) throw denied();
        if(input.requestId()==null || input.yuan()<10 || input.yuan()>9999999) throw bad("请填写 10 到 9999999 元的整数金额");
        String event="credit:"+input.requestId();
        var previous=db.values(Integer.class,"SELECT yuan FROM mall_ledger WHERE account_key=? AND event_key=?",account.key(),event);
        if(previous.isEmpty())entry(account.key(),event,"合作结算",input.yuan()/10,0,input.yuan());
        else if(previous.get(0)!=input.yuan())throw conflict("同一笔结算的金额不一致");
        return snapshot(account.key());
    }
    public Wallet place(Long customerId,Checkout input) {
        var a=open(customerId);
        if(input.requestId()==null || input.count()==null || input.count()<1 || input.count()>9) throw bad("请检查订单编号及数量");
        boolean mixed=!"积分兑换".equals(input.method());
        if(mixed && (!demo || !("支付宝".equals(input.method()) || "微信支付".equals(input.method())))) throw bad("请选择可用的兑换方式");
        var gift=db.one(Gift.class,"SELECT * FROM mall_products WHERE id=?",input.productId()).orElseThrow(CrmStore::missing);
        String address="商务礼遇".equals(gift.category()) ? null : encode(validate(input.delivery()));
        var old=db.one(Order.class,"SELECT * FROM mall_orders WHERE account_key=? AND request_id=?",a.key(),input.requestId().toString());
        if(old.isPresent()) {
            var o=old.get();
            if(o.productId()!=gift.id() || o.quantity()!=input.count() || !o.method().equals(input.method()) || !Objects.equals(o.delivery(),address))
                throw conflict("订单编号已使用，请核对原订单");
            return snapshot(a.key());
        }
        int points=(mixed?gift.mixed():gift.points())*input.count();
        if(available(a.key())<points)throw conflict("可用积分不足，请刷新后重试");
        if(db.write("UPDATE mall_products SET stock=stock-? WHERE id=? AND stock>=?",input.count(),gift.id(),input.count())!=1)
            throw conflict("商品库存不足，请刷新后重试");
        String id="PD"+UUID.randomUUID().toString().replace("-","");
        var date=now();
        db.write("""
            INSERT INTO mall_orders(id,account_key,actor_id,request_id,product_id,quantity,buyer,gift,total,cash,points,
                delivery,method,order_state,created_at,expires_at,paid_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,id,a.key(),a.actor(),input.requestId().toString(),gift.id(),input.count(),a.buyer(),gift.name(),gift.price()*input.count(),
            mixed?gift.cash()*input.count():0,points,address,input.method(),mixed?"待支付":"已完成",date,
            mixed?date.plusMinutes(15):null,mixed?null:date);
        entry(a.key(),"place:"+id,gift.name()+(mixed?" · 冻结":" · 兑换"),-points,mixed?points:0,0);
        return snapshot(a.key());
    }

    public Wallet change(Long customerId,String id,String action) {
        String key=open(customerId).key();
        var order=db.one(Order.class,"SELECT * FROM mall_orders WHERE account_key=? AND id=?",key,id).orElseThrow(CrmStore::missing);
        if(!demo && !"cancel".equals(action))throw denied();
        String next=switch(action) {
            case "pay" -> "已完成";
            case "cancel" -> "已取消";
            case "refund" -> "已退款";
            default -> throw bad("未知订单操作");
        };
        if(next.equals(order.orderState()))return snapshot(key);
        if("refund".equals(action)) {
            if(!"已完成".equals(order.orderState()))throw conflict("只有已完成订单可以退款");
        } else if(!"待支付".equals(order.orderState()) || !order.expiresAt().isAfter(now())) {
            throw conflict("订单已过期或状态已变化，请刷新");
        }
        transition(key,order,next);
        return snapshot(key);
    }

    private void transition(String key,Order order,String next) {
        boolean paid=next.equals("已完成"), refund=next.equals("已退款");
        db.write("UPDATE mall_orders SET order_state=?, paid_at=?, refunded_at=? WHERE id=?",next,
            paid?now():order.paidAt(),refund?now():null,order.id());
        if(!paid)db.write("UPDATE mall_products SET stock=stock+? WHERE id=?",order.quantity(),order.productId());
        entry(key,next+":"+order.id(),order.gift()+" · "+next,paid?0:order.points(),refund?0:-order.points(),0);
    }

    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void expire() {
        lock();
        expireDue();
    }
    private void expireDue() {
        var due=db.rows(Order.class,"SELECT * FROM mall_orders WHERE order_state='待支付' AND expires_at<=?",now());
        for(var order:due) transition(order.accountKey(),order,"已超时");
    }
}
