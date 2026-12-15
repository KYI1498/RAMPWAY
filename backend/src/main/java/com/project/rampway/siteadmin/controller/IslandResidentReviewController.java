package com.project.rampway.siteadmin.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.siteadmin.service.IslandResidentReviews;
import com.project.rampway.siteadmin.service.IslandResidentReviews.Application;
import com.project.rampway.siteadmin.service.IslandResidentReviews.Decision;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.LocalDate;

/** ADMIN과 SUPER_ADMIN에게 도서민 인증 대기 목록과 심사 기능을 제공합니다. */
@RestController
@RequestMapping("/api/admin/island-resident-applications")
public class IslandResidentReviewController {
    private final IslandResidentReviews reviews;

    IslandResidentReviewController(IslandResidentReviews reviews) {
        this.reviews = reviews;
    }

    /** 전체 신청 중 대기 상태인 건만 페이지로 반환합니다. */
    @GetMapping
    public ResponseEntity<AdminPage<Application>> pending(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return SiteAdminController.noStore(reviews.list(page, size));
    }

    /** 신청자와 항구, 신청에 저장된 증빙을 조회합니다. */
    @GetMapping("/{memberId}/{applicationId}")
    public ResponseEntity<Application> detail(@PathVariable @Positive long memberId,
            @PathVariable @Size(min = 1, max = 255) String applicationId) {
        return SiteAdminController.noStore(reviews.detail(memberId, applicationId));
    }

    /** 승인 또는 반려 결정을 로그인 세션의 심사자 ID로 기록합니다. */
    @PostMapping("/{memberId}/{applicationId}/decision")
    public ResponseEntity<Void> decide(@PathVariable @Positive long memberId,
            @PathVariable @Size(min = 1, max = 255) String applicationId,
            @Valid @RequestBody DecisionInput input, Principal reviewer) {
        reviews.decide(memberId, applicationId, Long.parseLong(reviewer.getName()),
                input.decision(), input.validUntil(), input.rejectionReason());
        return ResponseEntity.noContent().build();
    }

    public record DecisionInput(@NotNull Decision decision, LocalDate validUntil, String rejectionReason) {}
}
