package com.projectpandora.api.crm;

import java.util.List;
import org.springframework.web.bind.annotation.*;
import com.projectpandora.api.crm.MallService.*;

@RestController
@RequestMapping("/api/v1/mall")
class MallController {
    private final MallService mall;
    MallController(MallService mall) { this.mall=mall; }

    @GetMapping
    public Wallet wallet(@RequestParam(required=false) Long customerId) {return mall.wallet(customerId);}
    @GetMapping("/addresses")
    public List<Delivery> addresses(@RequestParam(required=false) Long customerId) {return mall.addresses(customerId);}
    @PostMapping("/addresses")
    public Wallet addresses(@RequestParam(required=false) Long customerId,@RequestBody AddressChange change) {
        return mall.addresses(customerId,change);
    }
    @PostMapping("/orders")
    public Wallet place(@RequestParam(required=false) Long customerId,@RequestBody Checkout input) {
        return mall.place(customerId,input);
    }
    @PostMapping("/orders/{id}/{action}")
    public Wallet change(@RequestParam(required=false) Long customerId,@PathVariable String id,@PathVariable String action) {
        return mall.change(customerId,id,action);
    }
    @PostMapping("/credits")
    public Wallet credit(@RequestParam(required=false) Long customerId,@RequestBody Credit input) {
        return mall.credit(customerId,input);
    }
    @GetMapping("/export")
    public List<Sale> export() {return mall.export();}
}
