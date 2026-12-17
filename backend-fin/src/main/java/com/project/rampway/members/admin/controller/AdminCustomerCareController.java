package com.project.rampway.members.admin.controller;
import com.project.rampway.members.admin.service.AdminCustomerCareService;
import com.project.rampway.common.dto.AdminPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@com.project.rampway.common.web.AdminEndpoint
@RequestMapping("/api/admin")
public class AdminCustomerCareController {
    private final AdminCustomerCareService service;
    public AdminCustomerCareController(AdminCustomerCareService service) { this.service=service; }
    public record Answer(@NotBlank @Size(max=5000) String content) {}
    public record Approval(@NotNull LocalDate validUntil) {}
    public record Rejection(@NotBlank @Size(max=2000) String reason) {}
    private long actor(Principal p) { return Long.parseLong(p.getName()); }
    private <T> ResponseEntity<T> response(T value) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(value); }
    @GetMapping("/inquiries")
    public ResponseEntity<AdminPage<JsonNode>> inquiries(Principal p,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) { return response(service.list(actor(p),false,status,page,size)); }
    @GetMapping("/inquiries/{id}")
    public ResponseEntity<JsonNode> inquiry(Principal p,@PathVariable UUID id) { return response(service.detail(actor(p),false,id)); }
    @PostMapping("/inquiries/{id}/answer")
    public ResponseEntity<JsonNode> answer(Principal p,@PathVariable UUID id,@Valid @RequestBody Answer body) { return response(service.answer(actor(p),id,body.content())); }
    @GetMapping("/resident-applications")
    public ResponseEntity<AdminPage<JsonNode>> applications(Principal p,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) { return response(service.list(actor(p),true,status,page,size)); }
    @GetMapping("/resident-applications/{id}")
    public ResponseEntity<JsonNode> application(Principal p,@PathVariable UUID id) { return response(service.detail(actor(p),true,id)); }
    @PostMapping("/resident-applications/{id}/approve")
    public ResponseEntity<JsonNode> approve(Principal p,@PathVariable UUID id,@Valid @RequestBody Approval body) { return response(service.review(actor(p),id,true,body.validUntil(),null)); }
    @PostMapping("/resident-applications/{id}/reject")
    public ResponseEntity<JsonNode> reject(Principal p,@PathVariable UUID id,@Valid @RequestBody Rejection body) { return response(service.review(actor(p),id,false,null,body.reason())); }
}