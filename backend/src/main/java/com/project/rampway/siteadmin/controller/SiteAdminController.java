package com.project.rampway.siteadmin.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.dto.AdminMemberResponse;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.siteadmin.repository.SiteAdminQueries;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/** 사이트 관리자용 예약·회원 이력과 취소·환불 대기 목록을 제공합니다. */
@RestController
@RequestMapping("/api/admin")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SiteAdminController {
    private final SiteAdminQueries queries;
    private final RampwayMemberRepository members;

    SiteAdminController(SiteAdminQueries queries, RampwayMemberRepository members) {
        this.queries = queries;
        this.members = members;
    }

    /** 회원·비회원 예약을 같은 목록에서 조회합니다. */
    @GetMapping("/reservations")
    public ResponseEntity<AdminPage<Map<String, Object>>> reservations(
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(required = false) String bookerType, @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdDate,
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(queries.reservations(keyword, bookerType, status, createdDate, memberId, page, size));
    }

    /** 예약에 연결된 여객·차량·결제·환불 정보를 조회합니다. */
    @GetMapping("/reservations/{id}")
    public ResponseEntity<Map<String, Object>> reservation(@PathVariable @Positive long id) {
        return noStore(queries.reservation(id));
    }

    /** 사이트 관리 범위에 속하는 일반 회원의 정보를 조회합니다. */
    @GetMapping("/members/{id}")
    public ResponseEntity<AdminMemberResponse> member(@PathVariable @Positive long id) {
        var member = members.findById(id).filter(account -> account.getRole() == MemberRole.USER)
                .orElseThrow(() -> new AdminRequestException(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다."));
        return noStore(AdminMemberResponse.from(member));
    }

    /** 지정 회원의 예약 목록을 조회합니다. */
    @GetMapping("/members/{id}/reservations")
    public ResponseEntity<AdminPage<Map<String, Object>>> memberReservations(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        member(id);
        return noStore(queries.reservations("", null, null, null, id, page, size));
    }

    /** 지정 회원의 문의 목록을 조회합니다. */
    @GetMapping("/members/{id}/inquiries")
    public ResponseEntity<AdminPage<Map<String, Object>>> memberInquiries(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        member(id);
        return noStore(queries.inquiries(null, id, "", page, size));
    }

    /** 예약 취소 요청을 상태별로 조회합니다. */
    @GetMapping("/cancellation-requests")
    public ResponseEntity<AdminPage<Map<String, Object>>> cancellations(@RequestParam(defaultValue = "REQUESTED") String status,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(queries.cancellations(status, page, size));
    }

    /** 사이트 관리자 대시보드와 같은 조건의 대기 환불 목록을 조회합니다. */
    @GetMapping("/refunds/pending")
    public ResponseEntity<AdminPage<Map<String, Object>>> pendingRefunds(
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(queries.refunds("REQUESTED", page, size));
    }

    static <T> ResponseEntity<T> noStore(T result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

}
