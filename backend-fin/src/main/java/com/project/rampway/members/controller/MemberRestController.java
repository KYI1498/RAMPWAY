package com.project.rampway.members.controller;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.service.MemberEmailChanges;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.members.dto.MemberActivityDtos;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.service.MemberService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

// 로그인한 회원의 프로필과 본인 활동 목록을 처리함
@RestController
@RequestMapping("/api/members/me")
public class MemberRestController {

    private final MemberService memberService;

    private final MemberEmailChanges emailChanges;

    // 프로필과 이메일 변경 서비스를 생성자로 주입한다.
    public MemberRestController(MemberService memberService, MemberEmailChanges emailChanges) {
        this.memberService = memberService;
        this.emailChanges = emailChanges;
    }

    // 새 주소로 인증번호를 보내고 화면이 확인 요청에 사용할 ID를 반환한다.
    @PostMapping("/email-change")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse startEmailChange(@AuthenticationPrincipal SessionPrincipal principal,
                                                       @Valid @RequestBody MemberDtos.EmailChange request) {
        return emailChanges.start(principal.memberId(), request);
    }

    // 입력한 코드가 본인에게 발급된 경우에만 새 주소를 적용한다.
    @PostMapping("/email-change/confirm")
    public MemberDtos.VerifiedEmail confirmEmailChange(@AuthenticationPrincipal SessionPrincipal principal,
                                                       @Valid @RequestBody AuthDtos.Verify request) {
        return emailChanges.confirm(principal.memberId(), request);
    }

    // 인증 세션의 회원 ID로 본인 프로필을 조회
    @GetMapping
    public MemberDtos.Profile getMyProfile(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        return memberService.getMyProfile(principal.memberId());
    }

    // JSON 요청을 검증한 뒤 수정된 프로필을 반환함
    @PatchMapping
    public MemberDtos.Profile updateMyProfile(
            @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody MemberDtos.ProfilePatch request
    ) {
        return memberService.updateMyProfile(principal.memberId(), request);
    }

    // 본인 계정을 탈퇴 처리하고 서옹하면 빈 204 응답을 반환함
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdrawMyAccount(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        memberService.withdrawMyAccount(principal.memberId());
    }

    // 약관 동의 이력을 페이지당 10건씩 조회 (페이징처리)
    @GetMapping("/consents")
    public PageResponse<MemberService.ConsentItem> getMyConsents(
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return memberService.getMyConsents(principal.memberId(),page);
    }

    // 세션에서 회원 ID를 꺼내 문의를 접수하고 최초 상세를 201로 반환한다.
    @PostMapping("/inquiries")
    @ResponseStatus(HttpStatus.CREATED)
    public MemberActivityDtos.InquiryDetail createInquiry(
            @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody MemberActivityDtos.InquiryRequest request
    ) {
        return memberService.createInquiry(principal.memberId(), request);
    }

    // 회원 ID는 세션에서 가져온다. 상태를 생략하면 본인의 모든 문의 상태가 조회 대상이다.
    @GetMapping("/inquiries")
    public PageResponse<MemberActivityDtos.InquiryItem> getMyInquiries(
            @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @ModelAttribute MemberActivityDtos.InquirySearch search
    ) {
        return memberService.getMyInquiries(principal.memberId(), search);
    }

    // 문의 UUID와 세션의 회원 ID를 함께 사용해 본인 문의 한 건을 조회한다.
    @GetMapping("/inquiries/{id}")
    public MemberActivityDtos.InquiryDetail getMyInquiry(
            @AuthenticationPrincipal SessionPrincipal principal, @PathVariable("id") UUID id
    ) {
        return memberService.getMyInquiry(principal.memberId(), id);
    }

    // 세션의 회원 ID로 조회하고, 미읽음 필터와 별도로 회원의 전체 미읽음 건수를 반환한다.
    @GetMapping("/notifications")
    public MemberActivityDtos.NotificationPage getMyNotifications(
            @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @ModelAttribute MemberActivityDtos.NotificationSearch search
    ) {
        return memberService.getMyNotifications(principal.memberId(), search);
    }

    // 화면 배지에 표시할 본인의 미읽음 개수만 반환하고 응답은 캐시에 저장하지 않는다.
    @GetMapping("/notifications/unread-count")
    public ResponseEntity<MemberActivityDtos.UnreadCount> getMyUnreadNotificationCount(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(memberService.getMyUnreadNotificationCount(principal.memberId()));
    }

    // 세션의 회원 ID로 본인 알림만 읽음 처리하고 남은 미읽음 개수를 반환한다.
    @PatchMapping("/notifications/{id}/read")
    public MemberActivityDtos.ReadNotification readMyNotification(
            @AuthenticationPrincipal SessionPrincipal principal, @PathVariable("id") UUID id
    ) {
        return memberService.readMyNotification(principal.memberId(), id);
    }

    // 요청 바디 없이 세션의 회원 ID로 본인 미읽음 알림을 모두 처리한다.
    @PatchMapping("/notifications/read-all")
    public MemberActivityDtos.ReadAll readAllMyNotifications(@AuthenticationPrincipal SessionPrincipal principal) {
        return memberService.readAllMyNotifications(principal.memberId());
    }
}
