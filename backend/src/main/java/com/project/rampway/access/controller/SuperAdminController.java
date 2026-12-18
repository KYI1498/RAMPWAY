package com.project.rampway.access.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.SuperAdminOverview;
import com.project.rampway.access.service.SuperAdminOverview.Activity;
import com.project.rampway.access.service.SuperAdminOverview.ActivityTarget;
import com.project.rampway.access.service.SuperAdminOverview.Gap;
import com.project.rampway.member.controller.AdminMemberController.ManagerRequest;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.dto.AdminMemberResponse;
import com.project.rampway.member.service.AdminMemberService;
import com.project.rampway.payment.service.AdminPaymentQueries;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Map;

/** 최고 관리자용 운영 조회, 관리 활동, 결제 및 관리자 계정 API를 제공합니다. */
@RestController
@RequestMapping("/api/admin")
public class SuperAdminController {
    private final SuperAdminOverview overview;
    private final AdminMemberService members;
    private final AdminPaymentQueries payments;

    public SuperAdminController(SuperAdminOverview overview, AdminMemberService members, AdminPaymentQueries payments) {
        this.overview = overview;
        this.members = members;
        this.payments = payments;
    }

    /** 전체 운항과 상태별 운항 목록을 조회합니다. */
    @GetMapping("/voyages")
    public ResponseEntity<AdminPage<Map<String, Object>>> voyages(@RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(overview.voyages(status, page, size));
    }

    /** 예약번호나 주문번호로 결제를 검색합니다. */
    @GetMapping("/payments")
    public ResponseEntity<AdminPage<Map<String, Object>>> payments(@RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(required = false) String status, @RequestParam(required = false) @Positive Long reservationId,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(payments.payments(keyword, status, reservationId, page, size));
    }

    /** 결제 한 건과 연결된 환불 요약을 조회합니다. */
    @GetMapping("/payments/{id}")
    public ResponseEntity<Map<String, Object>> payment(@PathVariable @Positive long id) {
        return noStore(payments.payment(id));
    }

    /** 대시보드와 같은 기준으로 담당 미배정 선박이나 기항지를 조회합니다. */
    @GetMapping("/assignment-gaps")
    public ResponseEntity<AdminPage<Map<String, Object>>> gaps(@RequestParam Gap target,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(overview.gaps(target, page, size));
    }

    /** 계정·환불·운항의 관리 활동을 시간순으로 조회합니다. */
    @GetMapping("/activities")
    public ResponseEntity<AdminPage<Activity>> activities(@RequestParam(required = false) ActivityTarget targetType,
            @RequestParam(required = false) @Positive Long targetId, @RequestParam(required = false) @Size(max = 40) String action,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(overview.activities(targetType == null ? null : targetType.name(), targetId, action, page, size));
    }

    /** 역할·상태·검색어로 관리자 계정을 조회합니다. */
    @GetMapping("/managers")
    public ResponseEntity<AdminPage<AdminMemberResponse>> managers(
            @RequestParam(required = false) MemberRole role, @RequestParam(required = false) MemberStatus status,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(AdminPage.from(members.managers(role, status, keyword, PageRequest.of(page, size, Sort.by("id").descending()))));
    }

    /** 일반 회원을 제외한 관리자 계정의 상세를 조회합니다. */
    @GetMapping("/managers/{id}")
    public ResponseEntity<AdminMemberResponse> manager(@PathVariable @Positive long id) {
        return noStore(members.manager(id));
    }

    /** 운영 관리자 계정을 만들고 역할을 지정합니다. */
    @PostMapping("/managers")
    public ResponseEntity<AdminMemberResponse> register(@Valid @RequestBody ManagerRequest body, Principal actor) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(members.createManager(
                Long.parseLong(actor.getName()), body.loginId(), body.email(), body.name(), body.phoneNumber(), body.role()));
    }

    private <T> ResponseEntity<T> noStore(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
