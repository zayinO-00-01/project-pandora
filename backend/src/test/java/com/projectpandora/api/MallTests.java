package com.projectpandora.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties="pandora.mall.demo=true") @AutoConfigureMockMvc @ActiveProfiles("test")
class MallTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    String token(String name) throws Exception {return TaskPolicyTestSupport.token(mvc,json,name);}
    JsonNode call(String who,String path,Object body,int expected) throws Exception {
        String url="/api/v1/mall"+path;
        var request=body==null ? get(url) : post(url).contentType("application/json").content(json.writeValueAsBytes(body));
        var response=mvc.perform(request.header("Authorization",who)).andReturn().getResponse();
        if(expected!=0)assertThat(response.getStatus()).as(path).isEqualTo(expected);
        return expected==0 ? json.valueToTree(response.getStatus()) : json.readTree(response.getContentAsByteArray());
    }
    Map<String,Object> order(int id,int count,String method){
        return new HashMap<>(Map.of("requestId",UUID.randomUUID().toString(),"productId",id,"count",count,"method",method,
            "delivery",Map.of("kind","公司","name","陈一","phone","13900000000","region","北京","street","一号楼")));
    }
    JsonNode wallet(String token)throws Exception{return call(token,"",null,200);}
    @Test @Transactional void retriesUseOneOrderAndCannotSpendSomeoneElsesPoints() throws Exception {
        String a=token("staff"), b=token("team_lead");
        var before=wallet(a);int stock=before.at("/gifts/0/stock").asInt();
        var input=order(1,2,"积分兑换");input.put("points",1);
        var saved=call(a,"/orders",input,200);
        String id=saved.at("/orders/0/id").asText();
        assertThat(saved.path("available").asInt()).isEqualTo(10200);
        assertThat(call(a,"/orders",input,200).path("orders").size()).isEqualTo(1);
        a=token("staff");
        assertThat(wallet(a).at("/orders/0/id").asText()).isEqualTo(id);
        assertThat(wallet(b).at("/gifts/0/stock").asInt()).isEqualTo(stock-2);
        input.put("count",3);call(a,"/orders",input,409);
        call(b,"/orders/"+id+"/refund",Map.of(),404);
        call(a,"/orders/"+id+"/refund",Map.of(),200);
        var restored=call(a,"/orders/"+id+"/refund",Map.of(),200);
        assertThat(restored.path("available").asInt()).isEqualTo(12600);
        assertThat(restored.at("/gifts/0/stock").asInt()).isEqualTo(stock);
        assertThat(restored.path("ledger").size()).isEqualTo(before.path("ledger").size()+2);
        call(a,"/orders",order(5,1,"积分兑换"),409);
        call(a,"/orders",order(1,0,"积分兑换"),400);
        var fractional=order(1,1,"积分兑换");fractional.put("count",1.5);call(a,"/orders",fractional,400);
        call(a,"/orders",Map.of("productId",1,"count",1,"method","积分兑换","requestId",UUID.randomUUID()),400);
        call(a,"/export",null,403);call(a,"?customerId=1",null,403);call(token("admin"),"",null,403);
    }
    @Test @Transactional void mixedPaymentCancelAndExpiryReleaseExactlyOnce() throws Exception {
        String a=token("staff");var mixed=order(1,1,"微信支付");
        var pending=call(a,"/orders",mixed,200);String id=pending.at("/orders/0/id").asText();
        assertThat(pending.path("frozen").asInt()).isEqualTo(800);
        String path="/orders/"+id;
        var paid=call(a,path+"/pay",Map.of(),200);
        assertThat(paid.path("frozen").asInt()).isZero();assertThat(paid.path("available").asInt()).isEqualTo(11800);
        call(a,path+"/cancel",Map.of(),409);call(a,path+"/refund",Map.of(),200);
        id=call(a,"/orders",order(1,1,"支付宝"),200).at("/orders/0/id").asText();
        call(a,"/orders/"+id+"/cancel",Map.of(),200);
        call(a,"/orders/"+id+"/pay",Map.of(),409);
        id=call(a,"/orders",order(1,1,"支付宝"),200).at("/orders/0/id").asText();
        db.update("UPDATE mall_orders SET expires_at='2020-01-01 00:00:00' WHERE id=?",id);
        call(a,"/orders/"+id+"/pay",Map.of(),409);
        var w=wallet(a);assertThat(w.path("available").asInt()).isEqualTo(12600);
        assertThat(w.at("/orders/0/state").asText()).isEqualTo("已超时");
    }
    @Test @Transactional void addressesAreScopedAndCreditCannotBeSelfIssued() throws Exception {
        String a=token("staff"),f=token("founder");
        var change=Map.of("revision",0,"addresses",List.of(order(1,1,"积分兑换").get("delivery")));
        call(a,"/addresses",change,200);
        assertThat(wallet(a).path("addresses").size()).isOne();assertThat(wallet(f).path("addresses").size()).isZero();
        call(a,"/addresses",change,409);
        var credit=Map.of("requestId",UUID.randomUUID(),"yuan",19);
        call(a,"/credits",credit,403);
        call(f,"/credits",credit,200);assertThat(call(f,"/credits",credit,200).path("available").asInt()).isEqualTo(12601);
        call(f,"/export",null,200);
    }
    @Test void lastItemHasOnlyOneBuyer() throws Exception {
        var a=token("leader");var b=token("team_lead");wallet(a);wallet(b);
        int stock=db.queryForObject("SELECT stock FROM mall_products WHERE id=3",Integer.class);
        var pool=Executors.newFixedThreadPool(2);
        try {
            db.update("UPDATE mall_products SET stock=1 WHERE id=3");
            var barrier=new CyclicBarrier(2);
            var calls=List.of(a,b).stream().map(t->pool.submit(()->{barrier.await(5,TimeUnit.SECONDS);return call(t,"/orders",order(3,1,"积分兑换"),0).asInt();})).toList();
            assertThat(List.of(calls.get(0).get(),calls.get(1).get())).containsExactlyInAnyOrder(200,409);
            assertThat(db.queryForObject("SELECT stock FROM mall_products WHERE id=3",Integer.class)).isZero();
        } finally {
            pool.shutdownNow();
            for(String t:List.of(a,b))for(var sale:wallet(t).path("orders"))if(sale.path("state").asText().equals("已完成"))call(t,"/orders/"+sale.path("id").asText()+"/refund",Map.of(),200);
            db.update("UPDATE mall_products SET stock=? WHERE id=3",stock);
        }
    }
}
