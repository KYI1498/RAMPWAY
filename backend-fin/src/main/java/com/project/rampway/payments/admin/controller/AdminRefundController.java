package com.project.rampway.payments.admin.controller;
import com.project.rampway.payments.admin.service.*;
import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.web.AdminEndpoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@AdminEndpoint
@RequestMapping("/api/admin/refunds")
public class AdminRefundController {
    private final AdminRefundService service;
    private final AdminRefundStore store;
    public AdminRefundController(AdminRefundService service,AdminRefundStore store) { this.service=service; this.store=store; }
    public record Rejection(@NotBlank @Size(max=2000) String reason) {}
    private long actor(Principal p) { return Long.parseLong(p.getName()); }
    private <T> ResponseEntity<T> response(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(Principal p,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) { return response(store.list(actor(p),status,page,size)); }
    @GetMapping("/{id}")
    public ResponseEntity<JsonNode> detail(Principal p,@PathVariable @Positive long id) { return response(store.detail(actor(p),id)); }
    @PostMapping("/{id}/execute")
    public ResponseEntity<JsonNode> execute(Principal p,@PathVariable @Positive long id) { return response(service.execute(actor(p),id,true)); }
    @PostMapping("/{id}/reconcile")
    public ResponseEntity<JsonNode> reconcile(Principal p,@PathVariable @Positive long id) { return response(service.execute(actor(p),id,false)); }
    @PostMapping("/{id}/reject")
    public ResponseEntity<JsonNode> reject(Principal p,@PathVariable @Positive long id,@Valid @RequestBody Rejection body) { return response(store.reject(actor(p),id,body.reason())); }
}