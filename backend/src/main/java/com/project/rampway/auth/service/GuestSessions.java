package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.entity.GuestBookingSession;
import com.project.rampway.auth.entity.GuestEmailChallenge;
import com.project.rampway.auth.repository.GuestBookingSessionRepository;
import com.project.rampway.auth.repository.GuestEmailChallengeRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 비회원 이메일 인증과 예약 범위 제한 세션을 관리한다.
@Service
@Transactional(readOnly = true)
public class GuestSessions {
    // SQL의 인증번호 수명·시도 제한과 메일 발송 제한을 적용한다.
    private static final Duration CODE_TTL = Duration.ofMinutes(5);
    private static final Duration SIGNUP_PROOF_TTL = Duration.ofMinutes(20);
    private static final String SIGNUP = "SIGNUP";
    // 이메일 변경 코드는 가입이나 비회원 인증에 사용할 수 없다.
    private static final String EMAIL_CHANGE = "EMAIL_CHANGE";
    private static final String SIGNUP_TOKEN = "signup-email";
    private static final int MAX_ATTEMPTS = 5;
    private static final int HOURLY_SEND_LIMIT = 5;
    private static final int MAX_GUEST_RESENDS = 5;
    private final SecureRandom random = new SecureRandom();
    private final GuestEmailChallengeRepository challenges;
    private final GuestBookingSessionRepository sessions;
    private final ReservationRepository reservations;
    private final JwtTokens tokens;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    // 잠금 대기 사이에 변경된 인증 상태를 DB에서 다시 읽는다.
    private final EntityManager entityManager;

    public GuestSessions(GuestEmailChallengeRepository challenges, GuestBookingSessionRepository sessions,
                         ReservationRepository reservations, JwtTokens tokens, JdbcTemplate jdbc,
                         ApplicationEventPublisher events, EntityManager entityManager) {
        this.challenges = challenges;
        this.sessions = sessions;
        this.reservations = reservations;
        this.tokens = tokens;
        this.jdbc = jdbc;
        this.events = events;
        this.entityManager = entityManager;
    }

    // 이메일 주소와 목적을 검증하고 관리용 토큰은 예약 한 건에 묶는다.
    @Transactional
    public AuthDtos.ChallengeResponse start(AuthDtos.ChallengeRequest request) {
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        String number = request.reservationNumber();
        String plate = request.plateNumber();
        Long reservationId = null;
        if (request.purpose() == AuthDtos.Purpose.MANAGE) {
            if (plate != null && !plate.isBlank()) {
                if (number != null && !number.isBlank()) throw invalidRequest();
                // 번호판과 이메일이 모두 일치하는 비회원 예약에만 인증을 발송한다.
                // 같은 차량의 예약이 여러 건이면 출항일로 범위를 좁힐 수 있다.
                var matches = jdbc.queryForList("""
                        select distinct coalesce(r.round_trip_root_id, r.id)
                        from public.reservations r
                        join public.reservation_vehicles rv on rv.reservation_id = r.id
                        join public.voyages v on v.id = r.voyage_id
                        where r.booker_type = 'GUEST' and lower(trim(r.booker_email)) = ?
                          and upper(regexp_replace(rv.plate_number, '[[:space:]-]', '', 'g')) =
                              upper(regexp_replace(?, '[[:space:]-]', '', 'g'))
                          and (cast(? as date) is null or v.operation_date = cast(? as date))
                        limit 2
                        """, Long.class, email, plate.strip(), request.operationDate(), request.operationDate());
                if (matches.size() != 1) {
                    return new AuthDtos.ChallengeResponse(UUID.randomUUID(), Instant.now().plus(CODE_TTL));
                }
                return deliver(request.purpose().name(), email, matches.get(0));
            }
            if (number == null || number.isBlank()) {
                throw invalidRequest();
            }
            // 주문번호로 인증하면 주문에 연결된 대표 예약에 MANAGE 권한을 부여한다.
            String lookupNumber = number.strip();
            reservationId = reservations.findGuestReservationIdByOrderNumber(lookupNumber, email)
                    .or(() -> reservations.findByReservationNumberAndBookerEmailAndBookerType(
                                    lookupNumber, email, "GUEST")
                            .map(reservation -> reservation.getRoundTripRootId() == null
                                    ? reservation.getId() : reservation.getRoundTripRootId()))
                    .orElse(null);
            if (reservationId == null) {
                // 존재하지 않는 예약도 동일 상태와 형식으로 응답한다.
                return new AuthDtos.ChallengeResponse(UUID.randomUUID(), Instant.now().plus(CODE_TTL));
            }
        } else if ((number != null && !number.isBlank()) || (plate != null && !plate.isBlank())
                || request.operationDate() != null) {
            throw invalidRequest();
        }
        return deliver(request.purpose().name(), email, reservationId);
    }

    // 이전 인증번호를 새 요청으로 교체한다.
    @Transactional
    public AuthDtos.ChallengeResponse resend(UUID challengeId) {
        GuestEmailChallenge challenge = challenges.findById(challengeId).orElse(null);
        if (challenge == null || !guestPurpose(challenge)) {
            return new AuthDtos.ChallengeResponse(challengeId, Instant.now().plus(CODE_TTL));
        }

        // 신규 발급과 같은 순서로 잠가 재발송·검증 요청이 겹쳐도 발급 상태를 다시 판단한다.
        lockDelivery(challenge.getEmail());
        challenge = challenges.lockById(challengeId).orElseThrow();
        entityManager.refresh(challenge, LockModeType.PESSIMISTIC_WRITE);
        if (challenge.getConsumedAt() != null || challenge.getRevokedAt() != null
                || challenge.getResendCount() >= MAX_GUEST_RESENDS) {
            return new AuthDtos.ChallengeResponse(challengeId, challenge.getExpiresAt());
        }
        // 기존 예약과 이메일의 범위는 재발송에서도 유지한다.
        return deliverLocked(challenge.getPurpose(), challenge.getEmail(), challenge.getReservationId(), null, challenge);
    }

    // 실패 횟수는 401을 반환해도 커밋되어 재시도로 우회할 수 없다.
    @Transactional(noRollbackFor = ApiException.class)
    public AuthDtos.GuestToken verify(AuthDtos.Verify request) {
        GuestEmailChallenge challenge = challenges.lockById(request.challengeId())
                .orElseThrow(ApiException::unauthorized);
        Instant now = Instant.now();
        if (!guestPurpose(challenge)) {
            throw ApiException.unauthorized();
        }
        validateCode(challenge, request.code(), now);
        // 검증에 성공한 인증번호는 동일 트랜잭션에서 소비한다.
        challenge.setConsumedAt(now);
        return issue(challenge.getId(), challenge.getEmail(), challenge.getPurpose(), challenge.getReservationId(), now);
    }

    // 공개 비회원 API는 예약용 인증번호만 허용한다.
    private static boolean guestPurpose(GuestEmailChallenge challenge) {
        return "CREATE".equals(challenge.getPurpose()) || "MANAGE".equals(challenge.getPurpose());
    }

    // 회원 행 잠금을 잡은 상태에서 최근 발송 횟수를 확인하고 이전 코드를 폐기한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public AuthDtos.ChallengeResponse startEmailChange(Long memberId, String email) {
        Instant now = Instant.now();
        var recent = challenges.findByMemberIdAndCreatedAtAfterOrderByCreatedAtDesc(
                memberId, now.minus(Duration.ofHours(1)));
        if (rateLimited(recent, now)) {
            throw emailRateLimited();
        }
        var response = deliver(EMAIL_CHANGE, email, null, memberId);
        for (GuestEmailChallenge prior : recent) {
            if (prior.getConsumedAt() == null && prior.getRevokedAt() == null) {
                prior.setRevokedAt(now);
            }
        }
        return response;
    }

    // 로그인한 회원에게 발급한 변경 코드만 검증하며 성공 시 같은 트랜잭션에서 한 번 소비한다.
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
    public String consumeEmailChange(Long memberId, AuthDtos.Verify request) {
        var challenge = challenges.findById(request.challengeId())
                .filter(value -> EMAIL_CHANGE.equals(value.getPurpose()) && memberId.equals(value.getMemberId()))
                .orElseThrow(ApiException::unauthorized);
        Instant now = Instant.now();
        validateCode(challenge, request.code(), now);
        challenge.setConsumedAt(now);
        return challenge.getEmail();
    }

    // 예약 인증과 별도 목적으로 가입 이메일 코드를 발송한다.
    @Transactional
    public AuthDtos.ChallengeResponse startSignup(String email) {
        return deliver(SIGNUP, email.strip().toLowerCase(Locale.ROOT), null);
    }

    // 코드를 한 번 검증하고 실제 회원가입에 제출할 이메일 증명을 발급한다.
    @Transactional(noRollbackFor = ApiException.class)
    public AuthDtos.SignupProof verifySignup(AuthDtos.Verify request) {
        GuestEmailChallenge challenge = challenges.lockById(request.challengeId())
                .orElseThrow(ApiException::unauthorized);
        Instant now = Instant.now();
        if (!SIGNUP.equals(challenge.getPurpose()) || challenge.getSignupVerifiedAt() != null) {
            throw ApiException.unauthorized();
        }
        validateCode(challenge, request.code(), now);
        challenge.setSignupVerifiedAt(now);
        Instant expires = now.plus(SIGNUP_PROOF_TTL);
        return new AuthDtos.SignupProof(tokens.issue(SIGNUP_TOKEN, challenge.getId().toString(), null, now, expires),
                expires);
    }

    // 이메일과 증명을 대조한 뒤 회원 INSERT와 같은 트랜잭션에서 증명을 소비한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void consumeSignup(String email, String raw) {
        var jwt = tokens.decode(raw);
        if (!SIGNUP_TOKEN.equals(jwt.getClaimAsString("kind"))) {
            throw ApiException.unauthorized();
        }
        UUID id;
        try {
            id = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw ApiException.unauthorized();
        }
        var challenge = challenges.lockById(id).orElseThrow(ApiException::unauthorized);
        if (!SIGNUP.equals(challenge.getPurpose()) || challenge.getSignupVerifiedAt() == null
                || challenge.getRevokedAt() != null || !email.equals(challenge.getEmail())
                || !Instant.now().isBefore(jwt.getExpiresAt())) {
            throw ApiException.unauthorized();
        }
        challenge.setRevokedAt(Instant.now());
    }

    // 인증 코드 확인은 목적 검증 후에만 수행하고 실패 횟수를 DB에 남긴다.
    private void validateCode(GuestEmailChallenge challenge, String code, Instant now) {
        if (challenge.getConsumedAt() != null || challenge.getRevokedAt() != null
                || !now.isBefore(challenge.getExpiresAt()) || challenge.getFailedAttempts() >= MAX_ATTEMPTS) {
            throw ApiException.unauthorized();
        }
        String expected = tokens.digest("otp:" + challenge.getId(), code);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                challenge.getCodeMac().getBytes(StandardCharsets.US_ASCII))) {
            challenge.setFailedAttempts(challenge.getFailedAttempts() + 1);
            throw ApiException.unauthorized();
        }
    }

    // 서명 검증 이후 토큰 MAC과 세션의 만료·폐기·소비 여부를 확인한다.
    public SessionPrincipal authenticate(Jwt jwt, String raw) {
        GuestBookingSession session = sessions.findByTokenHash(tokens.digest("guest", raw))
                .orElseThrow(ApiException::unauthorized);
        if (!usable(session, Instant.now()) || !session.getEmailChallengeId().toString().equals(jwt.getSubject())) {
            throw ApiException.unauthorized();
        }
        return new SessionPrincipal(null, session.getId(), Role.GUEST,
                session.getPurpose(), session.getEmail(), session.getReservationId());
    }

    // 프런트에서 현재 세션의 목적과 만료를 확인한다.
    public AuthDtos.GuestSession current(SessionPrincipal principal) {
        return view(sessions.findById(principal.sessionId()).filter(s -> usable(s, Instant.now()))
                .orElseThrow(ApiException::unauthorized));
    }

    // 종료한 세션의 토큰을 다음 요청부터 차단한다.
    @Transactional
    public void revoke(SessionPrincipal principal) {
        GuestBookingSession session = sessions.lockById(principal.sessionId()).orElseThrow(ApiException::unauthorized);
        if (session.getRevokedAt() == null) {
            session.setRevokedAt(Instant.now());
        }
    }

    // 예약 서비스가 예약 저장과 CREATE 토큰 소비를 하나의 트랜잭션으로 처리할 때 호출한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public AuthDtos.GuestToken consumeCreate(SessionPrincipal principal, Long reservationId) {
        if (principal.role() != Role.GUEST) {
            throw ApiException.forbidden();
        }
        GuestBookingSession session = sessions.lockById(principal.sessionId()).orElseThrow(ApiException::unauthorized);
        Instant now = Instant.now();
        if (!usable(session, now) || !"CREATE".equals(session.getPurpose())) {
            throw ApiException.forbidden();
        }
        // 이미 저장된 예약의 이메일과 비회원 유형을 서버에서 확인한다.
        var reservation = reservations.findById(reservationId).orElseThrow(ApiException::forbidden);
        if (!"GUEST".equals(reservation.getBookerType())
                || !Objects.equals(session.getEmail(), reservation.getBookerEmail())) {
            throw ApiException.forbidden();
        }
        session.setConsumedAt(now);
        return issue(session.getEmailChallengeId(), session.getEmail(), "MANAGE", reservationId, now);
    }

    // PostgreSQL 트랜잭션 잠금으로 멀티 인스턴스의 이메일 발송 제한을 직렬화한다.
    private AuthDtos.ChallengeResponse deliver(String purpose, String email, Long reservationId) {
        return deliver(purpose, email, reservationId, null);
    }

    // 수신 주소별 발송량을 회원 변경과 기존 인증에 공통으로 적용한다.
    private AuthDtos.ChallengeResponse deliver(String purpose, String email, Long reservationId, Long memberId) {
        lockDelivery(email);
        return deliverLocked(purpose, email, reservationId, memberId, null);
    }

    private void lockDelivery(String email) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 644341))", row -> {}, email);
    }

    private AuthDtos.ChallengeResponse deliverLocked(String purpose, String email, Long reservationId, Long memberId,
                                                      GuestEmailChallenge previous) {
        Instant now = Instant.now();
        var recent = challenges.findByEmailAndCreatedAtAfterOrderByCreatedAtDesc(email, now.minus(Duration.ofHours(1)));
        boolean guest = "CREATE".equals(purpose) || "MANAGE".equals(purpose);
        int limit = guest ? MAX_GUEST_RESENDS + 1 : HOURLY_SEND_LIMIT;
        if (rateLimited(recent, now, limit)) {
            // 제한에 막히면 현재 인증번호와 화면의 챌린지 ID를 그대로 유지한다.
            if (previous != null) {
                return new AuthDtos.ChallengeResponse(previous.getId(), previous.getExpiresAt());
            }
            if (memberId != null) {
                throw emailRateLimited();
            }
            // 제한 여부와 예약 존재 여부를 외부에 드러내지 않는다.
            return new AuthDtos.ChallengeResponse(UUID.randomUUID(), now.plus(CODE_TTL));
        }
        // 시간당 집계 범위보다 오래된 챌린지도 교체에 성공하면 폐기한다.
        if (previous != null) previous.setRevokedAt(now);
        // 같은 목적과 예약의 이전 코드는 재발송 시 폐기한다.
        for (GuestEmailChallenge prior : recent) {
            if (memberId == null && (previous == null || !previous.getId().equals(prior.getId()))
                    && purpose.equals(prior.getPurpose())
                    && Objects.equals(reservationId, prior.getReservationId())) {
                challenges.lockById(prior.getId()).ifPresent(locked -> {
                    entityManager.refresh(locked, LockModeType.PESSIMISTIC_WRITE);
                    if (locked.getConsumedAt() == null && locked.getRevokedAt() == null) {
                        locked.setRevokedAt(now);
                    }
                });
            }
        }
        UUID id = UUID.randomUUID();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        GuestEmailChallenge challenge = new GuestEmailChallenge();
        challenge.setId(id);
        challenge.setPurpose(purpose);
        challenge.setEmail(email);
        challenge.setReservationId(reservationId);
        challenge.setMemberId(memberId);
        challenge.setCodeMac(tokens.digest("otp:" + id, code));
        challenge.setFailedAttempts(0);
        challenge.setResendCount(previous == null ? 0 : previous.getResendCount() + 1);
        challenge.setCreatedAt(now);
        challenge.setExpiresAt(now.plus(CODE_TTL));
        challenges.save(challenge);
        String subject = switch (purpose) {
            case SIGNUP -> "RampWay 회원가입 인증번호";
            case EMAIL_CHANGE -> "RampWay 이메일 변경 인증번호";
            default -> "RampWay 비회원 인증번호";
        };
        events.publishEvent(new AuthMail(email, subject,
                "인증번호는 " + code + "입니다. 5분 이내에 입력해 주세요."));
        return new AuthDtos.ChallengeResponse(id, challenge.getExpiresAt());
    }

    // 같은 이메일의 최소 발송 간격은 1분이며 목적에 따라 시간당 상한을 적용한다.
    private static boolean rateLimited(java.util.List<GuestEmailChallenge> recent, Instant now) {
        return rateLimited(recent, now, HOURLY_SEND_LIMIT);
    }

    private static boolean rateLimited(java.util.List<GuestEmailChallenge> recent, Instant now, int limit) {
        return recent.size() >= limit
                || (!recent.isEmpty() && now.isBefore(recent.getFirst().getCreatedAt().plusSeconds(60)));
    }

    private static ApiException emailRateLimited() {
        return new ApiException(ErrorCode.EMAIL_CHANGE_RATE_LIMIT);
    }

    // DB 세션에는 JWT 원문 대신 MAC만 저장한다.
    private AuthDtos.GuestToken issue(UUID challengeId, String email, String purpose, Long reservationId, Instant now) {
        Instant expires = now.plus(JwtTokens.GUEST_TTL);
        String raw = tokens.issue("guest", challengeId.toString(), null, now, expires);
        GuestBookingSession session = new GuestBookingSession();
        session.setEmailChallengeId(challengeId);
        session.setPurpose(purpose);
        session.setEmail(email);
        session.setReservationId(reservationId);
        session.setTokenHash(tokens.digest("guest", raw));
        session.setCreatedAt(now);
        session.setExpiresAt(expires);
        sessions.save(session);
        return new AuthDtos.GuestToken(raw, view(session));
    }

    // 소비된 CREATE 세션과 만료·종료 세션을 차단한다.
    private static boolean usable(GuestBookingSession session, Instant now) {
        return session.getConsumedAt() == null && session.getRevokedAt() == null && now.isBefore(session.getExpiresAt());
    }

    // 세션의 공개 필드만 반환한다.
    private static AuthDtos.GuestSession view(GuestBookingSession session) {
        return new AuthDtos.GuestSession(session.getPurpose(), session.getEmail(), session.getReservationId(),
                session.getExpiresAt());
    }

    // 예약 번호와 목적의 조합이 잘못된 요청을 거절한다.
    private static ApiException invalidRequest() {
        return new ApiException(ErrorCode.INVALID_GUEST_PURPOSE);
    }

}
