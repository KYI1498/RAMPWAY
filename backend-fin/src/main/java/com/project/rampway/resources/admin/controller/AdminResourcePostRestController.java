package com.project.rampway.resources.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.resources.admin.dto.ResourcePostDto;
import com.project.rampway.resources.admin.service.AdminResourcePostService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Map;

// 자료실 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController("adminResourcePostRestController")
@RequestMapping("/api/admin/resources")
public class AdminResourcePostRestController {
    private final AdminResourcePostService posts;

    public AdminResourcePostRestController(AdminResourcePostService posts) {
        this.posts = posts;
    }

    // 자료실 게시물을 미삭제·게시 상태·검색어 조건으로 관리자 페이지 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<Map<String, Object>>> list(
            @RequestParam(required = false) ResourcePostDto.Status status,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(posts.list(status == null ? null : status.name(), keyword, page, size));
    }

    // 자료실 게시물 상세와 연결된 첨부 목록을 조회한다.
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable @Positive long id) {
        return noStore(posts.detail(id));
    }

    // 관리자가 자료실 게시물을 등록하고 작성자를 기록한다.
    @PostMapping
    public ResponseEntity<Map<String, Object>> create(
            @Valid @RequestBody ResourcePostDto.Write input, Principal actor) {
        return ResponseEntity.status(201)
                .body(posts.create(Long.parseLong(actor.getName()), input));
    }

    // 미삭제 자료실 게시물을 잠가 내용·게시 상태를 변경한다.
    @PatchMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(
            @PathVariable @Positive long id, @Valid @RequestBody ResourcePostDto.Write input) {
        return noStore(posts.update(id, input));
    }

    // 자료실 게시물을 삭제 상태로 표시해 이후 조회에서 제외한다.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable @Positive long id) {
        posts.delete(id);
        return ResponseEntity.noContent().build();
    }
}
