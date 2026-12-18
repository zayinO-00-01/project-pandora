package com.projectpandora.api;

import com.projectpandora.api.crm.CrmDemoSeed;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
public class PandoraApplication {

    public static void main(String[] args) {
        var option = "--seed-phase2-demo";
        var seed = Arrays.stream(args).filter(arg -> arg.equals(option) || arg.startsWith(option + "=")).toList();
        boolean examples = Arrays.asList(args).contains("--include-reception-examples");
        boolean benefits = Arrays.asList(args).contains("--include-entitlements");
        if ((benefits || examples) && seed.isEmpty()) throw new IllegalArgumentException("请同时指定 --seed-phase2-demo");
        if (seed.isEmpty()) {
            SpringApplication.run(PandoraApplication.class, args);
            return;
        }
        if (seed.size() != 1 || seed.get(0).equals(option))
            throw new IllegalArgumentException("用法：--seed-phase2-demo=管理员账号,运营账号,财务账号,行政账号");
        var accounts = CrmDemoSeed.Accounts.parse(seed.get(0).substring(option.length() + 1));
        var app = new SpringApplication(PandoraApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run(args)) {
            System.out.println(context.getBean(CrmDemoSeed.class).load(accounts, examples, benefits));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication
    @EnableScheduling
    static class Scheduling {}
}
