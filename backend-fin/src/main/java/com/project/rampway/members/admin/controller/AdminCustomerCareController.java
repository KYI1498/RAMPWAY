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
    // 상태·분류·제목으로 전체 문의를 검색한 뒤 요청한 페이지만 반환한다.
    public ResponseEntity<AdminPage<JsonNode>> inquiries(
            Principal p, @RequestParam(required=false) String status,
            @RequestParam(required=false) @Size(max=30) String category,
            @RequestParam(required=false) @Size(max=200) String keyword,
            @RequestParam(required=false) @Positive Long memberId,
            @RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="10") @Min(1) @Max(100) int size) {
        return response(service.inquiries(actor(p),status,category,keyword,memberId,page,size));
    }
    @GetMapping("/inquiries/{id}")
    public ResponseEntity<JsonNode> inquiry(Principal p,@PathVariable UUID id) { return response(service.detail(actor(p),false,id)); }
    // 현재 문의 데이터에 존재하는 분류를 필터 선택용으로 조회한다.
    @GetMapping("/inquiries/categories")
    public ResponseEntity<java.util.List<String>> categories(Principal p) { return response(service.inquiryCategories(actor(p))); }
    @PostMapping("/inquiries/{id}/answer")
    public ResponseEntity<JsonNode> answer(Principal p,@PathVariable UUID id,@Valid @RequestBody Answer body) { return response(service.answer(actor(p),id,body.content())); }
    // 이미 답변된 문의의 내용만 수정한다.
    @PatchMapping("/inquiries/{id}/answer")
    public ResponseEntity<JsonNode> editAnswer(Principal p,@PathVariable UUID id,@Valid @RequestBody Answer body) {
        return response(service.editAnswer(actor(p),id,body.content()));
    }
    @GetMapping("/resident-applications")
    public ResponseEntity<AdminPage<JsonNode>> applications(Principal p,@RequestParam(required=false) String status,
            @RequestParam(required=false) @Size(max=200) String keyword,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="10") @Min(1) @Max(100) int size) {
        return response(service.residentApplications(actor(p),status,keyword,page,size));
    }
    @GetMapping("/resident-applications/{id}")
    public ResponseEntity<JsonNode> application(Principal p,@PathVariable UUID id) { return response(service.detail(actor(p),true,id)); }
    // 증빙은 브라우저와 프록시에 저장되지 않도록 응답한다.
    @GetMapping("/resident-applications/{id}/evidence")
    public ResponseEntity<byte[]> evidence(Principal p,@PathVariable UUID id) {
        var file=service.evidence(actor(p),id);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }
    @PostMapping("/resident-applications/{id}/approve")
    public ResponseEntity<JsonNode> approve(Principal p,@PathVariable UUID id,@Valid @RequestBody Approval body) { return response(service.review(actor(p),id,true,body.validUntil(),null)); }
    @PostMapping("/resident-applications/{id}/reject")
    public ResponseEntity<JsonNode> reject(Principal p,@PathVariable UUID id,@Valid @RequestBody Rejection body) { return response(service.review(actor(p),id,false,null,body.reason())); }
}
