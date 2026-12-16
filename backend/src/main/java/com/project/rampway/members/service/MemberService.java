package com.project.rampway.members.service;

import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.dto.MemberActivityDtos;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberConsentRepository;
import com.project.rampway.members.repository.MemberRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

// 본인 프로필과 회원 문의·알림을 처리한다.
@Service
@Transactional(readOnly = true)
public class MemberService {

    private final MemberRepository memberRepository;
    private final MemberConsentRepository memberConsentRepository;
    private final RefreshSessionRepository refreshSessionRepository;
    private final ObjectMapper objectMapper;

    // 저장소와 JSON 변환기를 생성자로 주입받는다.
    public MemberService(
            MemberRepository memberRepository,
            MemberConsentRepository memberConsentRepository,
            RefreshSessionRepository refreshSessionRepository,
            ObjectMapper objectMapper
    ) {
        this.memberRepository = memberRepository;
        this.memberConsentRepository = memberConsentRepository;
        this.refreshSessionRepository = refreshSessionRepository;
        this.objectMapper = objectMapper;
    }

    // 약관 동의 목록의 한 행을 반환하는 응답 DTO임
    public record ConsentItem(String documentType, String documentVersion, Instant agreedAt) {}

    // 정지되거나 탈퇴한 계정은 회원 기능을 이용할 수 없음
    private Member requireActive(Member member) {
        if (!"ACTIVE".equals(member.getStatus()) || member.getDeletedAt() != null) {
            throw ApiException.unauthorized();
        }
        return member;
    }

    // 읽기 요청에서는 회원을 조회한 뒤 상태를 확인함
    private Member findActiveMember(Long memberId) {
        return requireActive(memberRepository.findById(memberId)
                .orElseThrow(ApiException::unauthorized));
    }

    // 변경 요청에서는 회원 행을 잠근 뒤 상태를 확인한다.
    private Member lockActiveMember(Long memberId) {
        return requireActive(memberRepository.lockById(memberId)
                .orElseThrow(ApiException::unauthorized));
    }

    // 회원 엔티티에서 공개 프로필에 필요한 값만 꺼낸다.
    private MemberDtos.Profile toProfile(Member member) {
        return new MemberDtos.Profile(
                member.getId(), member.getLoginId(), member.getName(), member.getEmail(),
                member.getPhoneNumber(), member.getBirthDate(), member.getGender(),
                member.getRole(), member.getEmailVerifiedAt(), member.allowsEmailChange()
        );
    }

    // 공백만 있는 입력은 공통 입력 오류로 처리한다.
    private String requireText(String value) {
        String text = value.strip();
        if (text.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_INPUT);
        }
        return text;
    }

    // 회원 활동의 JSON 행을 응답 DTO로 변환한다.
    private <T> T readActivity(String row, Class<T> type) {
        return objectMapper.readerFor(type)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue(row);
    }

    // 본인의 프로필을 조회한다.
    public MemberDtos.Profile getMyProfile(Long memberId) {
        return toProfile(findActiveMember(memberId));
    }

    // 요청에서 값이 들어온 항목만 수정한다.
    @Transactional
    public MemberDtos.Profile updateMyProfile(Long memberId, MemberDtos.ProfilePatch request) {
        Member member = lockActiveMember(memberId);
        // 프로필 수정 요청으로는 인증된 이메일을 변경할 수 없다.
        if (request.email() != null && !member.getEmail().equalsIgnoreCase(request.email().strip())) {
            throw new ApiException(ErrorCode.EMAIL_CHANGE_VERIFICATION_REQUIRED);
        }

        member.updateProfile(
                request.name() == null ? member.getName() : requireText(request.name()),
                request.phone() == null ? member.getPhoneNumber() : requireText(request.phone()),
                request.birthDate() == null ? member.getBirthDate() : request.birthDate(),
                request.gender() == null ? member.getGender() : requireText(request.gender())
        );
        return toProfile(member);
    }

    // 탈퇴 상태 변경과 기존 로그인 세션 폐기를 함께 처리한다.
    @Transactional
    public void withdrawMyAccount(Long memberId) {
        Member member = lockActiveMember(memberId);
        Instant now = Instant.now();
        member.withdraw(now);
        refreshSessionRepository.revokeAllForMember(memberId, now);
    }

    // 본인의 약관 동의 이력을 10건씩 조회한다.
    public PageResponse<ConsentItem> getMyConsents(Long memberId, Integer page) {
        findActiveMember(memberId);
        var consents = memberConsentRepository
                .findByMemberIdOrderByAgreedAtDescDocumentTypeAscDocumentVersionAsc(
                        memberId, ListPaging.request(page))
                .map(consent -> new ConsentItem(
                        consent.getDocumentType(), consent.getDocumentVersion(), consent.getAgreedAt()));
        return PageResponse.from(consents);
    }

    // 회원 행을 먼저 잠가 동시에 접수하는 문의가 서로 덮어쓰이지 않도록 한다.
    @Transactional
    public MemberActivityDtos.InquiryDetail createInquiry(Long memberId, MemberActivityDtos.InquiryRequest request) {
        Member member = lockActiveMember(memberId);
        var inquiry = new MemberActivityDtos.InquiryDetail(UUID.randomUUID(), requireText(request.category()),
                requireText(request.title()), requireText(request.content()), MemberActivityDtos.InquiryStatus.RECEIVED,
                Instant.now(), null);
        // 식별자, 접수 상태, 시각은 서버가 정한다. 접수 시점에는 관리자 답변이 없다.
        member.addInquiry(inquiry.id(), inquiry.category(), inquiry.title(), inquiry.content(),
                inquiry.status().name(), inquiry.createdAt());
        return inquiry;
    }

    // 본인의 문의를 상태별로 필터링해 10건씩 조회한다.
    public PageResponse<MemberActivityDtos.InquiryItem> getMyInquiries(
            Long memberId, MemberActivityDtos.InquirySearch search
    ) {
        findActiveMember(memberId);
        String status = search.status() == null ? null : search.status().name();
        var inquiries = memberRepository
                .pageOwnInquiries(memberId, status, ListPaging.request(search.page()))
                .map(row -> readActivity(row, MemberActivityDtos.InquiryItem.class));
        return PageResponse.from(inquiries);
    }

    // 소유자의 문의 배열에서만 찾는다. 저장된 답변이 있으면 내용과 작성 시각을 함께 반환한다.
    public MemberActivityDtos.InquiryDetail getMyInquiry(Long memberId, UUID id) {
        findActiveMember(memberId);
        String inquiry = memberRepository.findOwnInquiry(memberId, id.toString())
                .orElseThrow(() -> new ApiException(ErrorCode.INQUIRY_NOT_FOUND));
        return readActivity(inquiry, MemberActivityDtos.InquiryDetail.class);
    }

    // 본인의 알림을 10건씩 조회하고 전체 미읽음 개수를 함께 반환한다.
    public MemberActivityDtos.NotificationPage getMyNotifications(
            Long memberId, MemberActivityDtos.NotificationSearch search
    ) {
        findActiveMember(memberId);
        var notifications = memberRepository
                .pageOwnNotifications(memberId, Boolean.TRUE.equals(search.unreadOnly()),
                        ListPaging.request(search.page()))
                .map(row -> readActivity(row, MemberActivityDtos.Notification.class));

        return MemberActivityDtos.NotificationPage.from(
                PageResponse.from(notifications), memberRepository.countUnreadNotifications(memberId));
    }

    // 활성 회원 본인의 읽지 않은 알림만 세며, 알림 목록은 조회하지 않는다.
    public MemberActivityDtos.UnreadCount getMyUnreadNotificationCount(Long memberId) {
        findActiveMember(memberId);
        return new MemberActivityDtos.UnreadCount(memberRepository.countUnreadNotifications(memberId));
    }

    // 회원 행을 잠가 읽음 요청이 겹쳐도 한 알림의 최초 읽은 시각을 보존한다.
    @Transactional
    public MemberActivityDtos.ReadNotification readMyNotification(Long memberId, UUID id) {
        Member member = lockActiveMember(memberId);
        Instant readAt = member.readNotification(id, Instant.now()).orElseThrow(() ->
                new ApiException(ErrorCode.NOTIFICATION_NOT_FOUND));

        // DB 집계에 방금 처리한 알림이 반영되도록 같은 트랜잭션 안에서 변경을 먼저 반영한다.
        memberRepository.flush();
        return new MemberActivityDtos.ReadNotification(id, readAt, memberRepository.countUnreadNotifications(memberId));
    }

    // 한 건 읽음 처리와 같은 회원 행을 잠가 동시에 들어온 요청이 서로 덮어쓰지 않도록 한다.
    @Transactional
    public MemberActivityDtos.ReadAll readAllMyNotifications(Long memberId) {
        Member member = lockActiveMember(memberId);
        long updatedCount = member.readAllNotifications(Instant.now());
        // 잠근 회원의 모든 미읽음 알림을 처리했으므로 이 요청 직후 남은 개수는 0이다.
        return new MemberActivityDtos.ReadAll(updatedCount, 0);
    }
}
