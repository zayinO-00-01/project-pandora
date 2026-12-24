package com.projectpandora.api.crm;

import static com.projectpandora.api.crm.CrmStore.bad;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/crm")
class CrmController {
    private final CrmAccess access;
    private final CrmWorkspace work;
    private final CrmCommerce commerce;
    private final CrmContracts contracts;
    private final CrmCustomerProfiles profiles;

    CrmController(CrmAccess access, CrmWorkspace work, CrmCommerce commerce, CrmContracts contracts, CrmCustomerProfiles profiles) {
        this.access = access;
        this.work = work;
        this.commerce = commerce;
        this.contracts = contracts;
        this.profiles = profiles;
    }

    record Text(String text) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void rejectExtraField(String key, Object value) {
            throw new IllegalArgumentException("仅可提交服务内容");
        }
    }
    record Reason(String reason) {}

    record Use(Long serviceId) {}
    record Grants(Set<String> permissions) {}

    @GetMapping("/dashboard")
    public CrmWorkspace.Dashboard dashboard() { return work.dashboard(commerce); }
    @PutMapping("/customers/{id}/access/{userId}")
    public Map<String,Boolean> access(@PathVariable long id,@PathVariable long userId,@RequestBody CrmWorkspace.AccessChange change) {
        work.updateAccess(id,userId,change);
        return Map.of("saved",true);
    }
    @PostMapping("/services/{id}/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirm(@PathVariable long id) { work.confirmArrangement(id); }
    record Membership(String plan) {}
    @PutMapping("/orders/{id}/plan")
    public CrmCommerce.OrderView assignPlan(@PathVariable long id,@RequestBody Membership input) {
        return commerce.assignPlan(id,input.plan());
    }
    @GetMapping("/capabilities")
    public CrmAccess.Capabilities capabilities() { return access.capabilities(); }
    @GetMapping("/members")
    public List<CrmAccess.Member> members() { return access.members(); }
    @GetMapping("/customers")
    public List<CrmWorkspace.CustomerView> customers(@RequestParam(required = false) String q) { return work.customers(q); }
    @GetMapping("/customers/needing-finance-handler")
    public List<Long> customersNeedingFinanceHandler() { return commerce.customersNeedingFinanceHandler(); }
    @PostMapping("/customers")
    @ResponseStatus(HttpStatus.CREATED)
    public CrmWorkspace.CustomerView customer(@RequestBody CrmWorkspace.CustomerInput input) { return work.saveCustomer(null, input); }
    @GetMapping("/customers/{id}")
    public CrmWorkspace.CustomerDetail customer(@PathVariable long id) { return work.detail(id); }
    @PutMapping("/customers/{id}")
    public CrmWorkspace.CustomerView customer(@PathVariable long id, @RequestBody CrmWorkspace.CustomerInput input) {
        return work.saveCustomer(id, input);
    }
    @GetMapping("/customers/{id}/viewers")
    public List<Long> viewers(@PathVariable long id) { return work.viewers(id); }
    @PutMapping("/customers/{id}/viewers/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void grantViewer(@PathVariable long id, @PathVariable long userId) { work.setViewer(id, userId, true); }
    @DeleteMapping("/customers/{id}/viewers/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeViewer(@PathVariable long id, @PathVariable long userId) { work.setViewer(id, userId, false); }
    @GetMapping("/customers/{id}/contact-viewers")
    public List<Long> contactViewers(@PathVariable long id) { return work.contactViewers(id); }
    @PutMapping("/customers/{id}/contact-viewers/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void grantContactViewer(@PathVariable long id, @PathVariable long userId) { work.setContactViewer(id, userId, true); }
    @DeleteMapping("/customers/{id}/contact-viewers/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeContactViewer(@PathVariable long id, @PathVariable long userId) { work.setContactViewer(id, userId, false); }
    @GetMapping("/customers/{id}/grants")
    public List<CrmCustomerProfiles.Grant> profileGrants(@PathVariable long id) { return profiles.list(id); }
    @PutMapping("/customers/{id}/grants")
    public Map<String, Boolean> profileGrant(@PathVariable long id, @RequestBody CrmCustomerProfiles.GrantInput input) {
        profiles.save(id, input);
        return Map.of("saved", true);
    }
    @DeleteMapping("/customers/{id}/grants/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeProfileGrant(@PathVariable long id, @PathVariable long userId) { profiles.revoke(id, userId); }

    @GetMapping("/customers/{id}/orders")
    public List<CrmCommerce.OrderView> orders(@PathVariable long id) { return commerce.orders(id); }
    @GetMapping("/services")
    public List<CrmWorkspace.ServiceView> services(@RequestParam(required = false) String status,
                                                   @RequestParam(required = false) Long employeeId) {
        return work.services(status, employeeId);
    }
    @PostMapping("/services")
    @ResponseStatus(HttpStatus.CREATED)
    public CrmWorkspace.ServiceDetail service(@RequestBody CrmWorkspace.ServiceInput input) { return commerce.register(null, input); }
    @GetMapping("/services/{id}")
    public CrmWorkspace.ServiceDetail service(@PathVariable long id) { return work.serviceDetail(id); }
    @PutMapping("/services/{id}")
    public CrmWorkspace.ServiceDetail service(@PathVariable long id, @RequestBody CrmWorkspace.ServiceInput input) {
        return commerce.register(id, input);
    }
    @PutMapping("/services/{id}/status")
    public CrmWorkspace.ServiceDetail status(@PathVariable long id, @RequestBody CrmWorkspace.ChangeStatus input) {
        return commerce.changeStatus(id, input);
    }
    @PostMapping("/services/{id}/transfer")
    public Map<String, String> transfer(@PathVariable long id, @RequestBody CrmWorkspace.Transfer input) {
        work.transfer(id, input);
        return Map.of("message", "已转交");
    }
    @PostMapping("/services/{id}/notes")
    public CrmWorkspace.ServiceDetail note(@PathVariable long id, @RequestBody Text input) { return work.addNote(id, input.text()); }

    @PostMapping("/services/{id}/corrections")
    public Map<String, String> correct(@PathVariable long id, @RequestBody CrmWorkspace.Correction input) {
        commerce.correctService(id, input);
        return Map.of("message", "已更正");
    }
    @PutMapping("/orders/{id}/cashback")
    public CrmCommerce.OrderView cashback(@PathVariable long id, @RequestBody CrmCommerce.Cashback input) {
        return commerce.cashback(id,input);
    }
    @PostMapping("/orders/{id}/uses")
    public CrmCommerce.OrderView use(@PathVariable long id, @RequestBody Use input) {
        if (input.serviceId() == null) throw bad("请选择已完成的观演服务");
        return commerce.useCard(id, input.serviceId());
    }
    @PostMapping("/orders/{id}/uses/{useId}/reverse")
    public CrmCommerce.OrderView reverse(@PathVariable long id, @PathVariable long useId, @RequestBody Reason input) {
        return commerce.reverse(id, useId, input.reason());
    }
    record ShopOrder(String memberNumber,String orderNumber,String product,java.math.BigDecimal amount,
            java.math.BigDecimal refundAmount,LocalDate paidOn,LocalDate refundedOn,String name,String phone,
            long ownerId,java.math.BigDecimal orderAmount,String productDescription,java.time.LocalDateTime orderedAt,
            LocalDate membershipExpiresOn,java.math.BigDecimal cashbackAmount) {
        String csv() {
            var refunded=refundAmount==null?java.math.BigDecimal.ZERO:refundAmount;
            String state=paidOn==null?"UNPAID":refunded.signum()==0?"PAID":
                refunded.compareTo(amount==null?java.math.BigDecimal.ZERO:amount)==0?"REFUNDED":"PARTIAL_REFUND";
            var cells=java.util.stream.Stream.of("mall-export",memberNumber,orderNumber,product==null?"GENERAL":product,
                state,amount,refunded,paidOn,refundedOn,name,phone,ownerId,orderAmount,productDescription,orderedAt,
                membershipExpiresOn,cashbackAmount).map(v->java.util.Objects.toString(v,""))
                .map(v->"\""+v.replace("\"","\"\"")+"\"").collect(java.util.stream.Collectors.joining(","));
            return String.join(",",CrmCsv.MALL_HEADER)+",cashbackAmount\n"+cells;
        }
    }
    @PostMapping("/admin/shop-sync")
    public CrmCommerce.ImportResult sync(@RequestBody ShopOrder order) {
        return commerce.importOrders(new CrmCommerce.ImportInput(order.csv(),java.util.Map.of(),true));
    }
    @PostMapping("/admin/imports")
    public CrmCommerce.ImportResult importOrders(@RequestBody CrmCommerce.ImportInput input) { return commerce.importOrders(input); }
    @GetMapping("/admin/imports")
    public List<CrmCommerce.ImportEvent> imports() { return commerce.imports(); }
    @PostMapping("/admin/imports/matches")
    public List<CrmWorkspace.CustomerView> importMatches(@RequestBody CrmWorkspace.Match input) { return commerce.importMatches(input); }
    @GetMapping("/admin/revenue")
    public CrmCommerce.Revenue revenue(@RequestParam(required = false) String month) { return commerce.revenue(month); }
    @GetMapping("/admin/shop-cash")
    public List<CrmCommerce.ShopCash> shopCash(@RequestParam(required = false) String month) { return commerce.shopCash(month); }
    @GetMapping("/admin/receivables")
    public List<CrmCommerce.Receivable> receivables() { return commerce.receivables(); }
    @PutMapping("/admin/receivables/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receivables(@PathVariable long id, @RequestBody CrmCommerce.ReceivableInput input) { commerce.receivable(id, input); }
    @GetMapping("/admin/receivables/{id}/cash")
    public List<CrmCommerce.CashLine> cash(@PathVariable long id) { return commerce.entries(id); }
    @PostMapping("/admin/receivables/{id}/cash")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cash(@PathVariable long id, @RequestBody CrmCommerce.CashInput input) { commerce.cash(id, input); }
    @GetMapping("/admin/staff")
    public List<CrmContracts.Staff> staff() { return contracts.staff(); }
    @PutMapping("/admin/staff/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void staff(@PathVariable long id, @RequestBody CrmContracts.StaffInput input) { contracts.saveStaff(id, input); }
    @GetMapping("/roster")
    public List<CrmCommerce.RosterEntry> roster() { return commerce.roster(); }


    @GetMapping("/customers/{id}/admission")
    public CrmCommerce.Admission admission(@PathVariable long id, @RequestParam String kind,
            @RequestParam java.time.LocalDate day, @RequestParam int showLevel, @RequestParam String cardType) {
        return commerce.preview(id,kind,day,showLevel,cardType);
    }

    @GetMapping("/admin/contracts")
    public List<CrmContracts.Contract> contracts(@RequestParam(required = false) Long userId) { return contracts.list(userId); }
    @PostMapping(value = "/admin/contracts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> archive(@RequestParam long userId, @RequestParam String title,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startOn,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endOn,
        @RequestParam MultipartFile file) throws IOException {
        return Map.of("id", contracts.archive(userId, title, startOn, endOn, file));
    }
    @PutMapping("/admin/contracts/{id}/dates")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dates(@PathVariable long id, @RequestBody CrmContracts.Dates input) { contracts.updateDates(id, input); }
    @GetMapping("/admin/contracts/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable long id) {
        var pdf = contracts.pdf(id);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.fileName(), StandardCharsets.UTF_8).build().toString())
            .body(pdf.pdfData());
    }
    @PostMapping("/admin/contract-reminders")
    public CrmContracts.ReminderResult remind() { return contracts.manualReminders(); }
    @GetMapping("/admin/permissions/{id}")
    public Set<String> grants(@PathVariable long id) { return access.inspect(id); }
    @PutMapping("/admin/permissions/{id}")
    public Set<String> grants(@PathVariable long id, @RequestBody Grants input) { return access.grant(id, input.permissions()); }
}
