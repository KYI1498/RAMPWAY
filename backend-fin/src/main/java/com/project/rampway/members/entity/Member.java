package com.project.rampway.members.entity;

import jakarta.persistence.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.Optional;
import com.project.rampway.security.Role;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// members 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "members")
@DynamicInsert
@org.hibernate.annotations.DynamicUpdate
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Member {
    // JPA가 DB에서 회원을 읽을 때 사용하는 기본 생성자다.
    protected Member() {
    }

    // 이메일이 검증된 신규 회원을 생성한다.
    public Member(String loginId, String passwordHash, String name, String email, String phoneNumber,
                  LocalDate birthDate, String gender, String googleSubject, Instant emailVerifiedAt) {
        this.loginId = loginId;
        this.passwordHash = passwordHash;
        this.name = name;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.birthDate = birthDate;
        this.gender = gender;
        this.googleSubject = googleSubject;
        this.emailVerifiedAt = emailVerifiedAt;
        this.role = Role.USER;
        this.status = "ACTIVE";
    }

    // 서비스가 기존 값과 요청 값을 합친 프로필을 적용한다.
    public void updateProfile(String name, String phoneNumber, LocalDate birthDate, String gender) {
        this.name = name;
        this.phoneNumber = phoneNumber;
        this.birthDate = birthDate;
        this.gender = gender;
    }

    // 소셜 제공자가 하나라도 연결된 계정은 이메일 변경을 제공하지 않는다.
    public boolean allowsEmailChange() {
        return googleSubject == null && naverSubject == null && kakaoSubject == null;
    }

    // 주소가 바뀌면 이전 이메일의 인증과 비밀번호 재설정 링크를 무효화한다.
    public void changeVerifiedEmail(String email, Instant verifiedAt) {
        this.email = email;
        this.emailVerifiedAt = verifiedAt;
        this.passwordResetTokenHash = null;
    }

    // 회원 행을 남기고 탈퇴 상태와 시각을 함께 기록한다.
    public void withdraw(Instant now) {
        this.status = "WITHDRAWN";
        this.deletedAt = now;
        this.passwordResetTokenHash = null;
    }

    // 재가입 시 이전 회원 ID와 예약 이력은 그대로 두고 로그인 식별자만 보관용 값으로 교체한다.
    public void releaseWithdrawnSocialIdentity() {
        if (!"WITHDRAWN".equals(status) || deletedAt == null) {
            throw new IllegalStateException("Only a withdrawn account can release its social identity");
        }
        String archiveKey = "withdrawn-" + UUID.randomUUID();
        email = archiveKey + "@account.invalid";
        emailVerifiedAt = null;
        if (googleSubject != null) googleSubject = archiveKey;
        if (naverSubject != null) naverSubject = archiveKey;
        if (kakaoSubject != null) kakaoSubject = archiveKey;
    }

    // 권한과 상태 변경의 승인 및 세션 폐기는 관리자 서비스에서 처리한다.
    public void changeManagedRole(Role role) {
        this.role = role;
    }

    public void changeManagedStatus(String status) {
        this.status = status;
    }

    // 로그인 성공 시각을 기록한다.
    public void recordLogin(Instant now) {
        this.lastLoginAt = now;
    }

    // 아이디 안내 메일 요청 시각을 기록한다.
    public void recordLoginIdMailRequest(Instant now) {
        this.loginIdMailRequestedAt = now;
    }

    // 재설정 요청 시각과 새 토큰의 해시를 동시에 기록한다.
    public void issuePasswordReset(Instant now, String tokenHash) {
        this.passwordResetRequestedAt = now;
        this.passwordResetTokenHash = tokenHash;
    }

    // 비밀번호를 바꾸고 이전 재설정 링크를 폐기한다.
    public void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
        this.passwordResetTokenHash = null;
    }

    // 검증을 마친 Google 계정의 고유 ID를 연결한다.
    public void linkGoogleAccount(String googleSubject) {
        this.googleSubject = googleSubject;
    }

    // OAuth 계정은 제공자가 발급한 불변 식별자로 연결한다.
    public void linkNaverAccount(String subject) {
        this.naverSubject = subject;
    }

    public void linkKakaoAccount(String subject) {
        this.kakaoSubject = subject;
    }

    // 기존 문의를 보존한 새 JSON 배열에 문의를 추가해 Hibernate가 변경을 감지하도록 한다.
    public void addInquiry(UUID id, String category, String title, String content, String status, Instant createdAt) {
        ArrayNode updated = (ArrayNode) inquiries.deepCopy();
        updated.addObject()
                .put("id", id.toString())
                .put("category", category)
                .put("title", title)
                .put("content", content)
                .put("status", status)
                .put("createdAt", createdAt.toString())
                .putNull("answer");
        inquiries = updated;
    }

    // 기존 회원 행에 문의와 알림을 저장하며 조회는 페이지 단위로 분리한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "inquiries", columnDefinition = "jsonb", nullable = false)
    private JsonNode inquiries = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "notifications", columnDefinition = "jsonb", nullable = false)
    private JsonNode notifications = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();

    // 이 회원의 알림 배열에서 ID를 찾아 미읽음일 때만 최초 읽은 시각을 기록한다.
    public Optional<Instant> readNotification(UUID id, Instant now) {
        String notificationId = id.toString();
        for (int index = 0; index < notifications.size(); index++) {
            JsonNode notification = notifications.get(index);
            if (!notificationId.equals(notification.path("id").asText())) {
                continue;
            }
            if (notification.hasNonNull("readAt")) {
                return Optional.of(Instant.parse(notification.get("readAt").asText()));
            }

            // 기존 알림은 보존하고 새 배열을 할당해 Hibernate가 JSON 변경을 감지하게 한다.
            ArrayNode updated = (ArrayNode) notifications.deepCopy();
            ((ObjectNode) updated.get(index)).put("readAt", now.toString());
            notifications = updated;
            return Optional.of(now);
        }
        return Optional.empty();
    }

    // 미읽음 알림에만 같은 시각을 기록하고 이미 읽은 알림의 최초 시각은 보존한다.
    public long readAllNotifications(Instant now) {
        ArrayNode updated = null;
        long updatedCount = 0;
        for (int index = 0; index < notifications.size(); index++) {
            if (notifications.get(index).hasNonNull("readAt")) {
                continue;
            }
            // 실제로 바뀌는 알림이 있을 때만 배열을 복사해 변경을 감지하게 한다.
            if (updated == null) {
                updated = (ArrayNode) notifications.deepCopy();
            }
            ((ObjectNode) updated.get(index)).put("readAt", now.toString());
            updatedCount++;
        }
        if (updated != null) {
            notifications = updated;
        }
        return updatedCount;
    }

    // 브라우저 소셜 연동에서 제공자별 불변 사용자 ID를 저장한다.
    @Column(name = "naver_subject", length = 255, unique = true)
    private String naverSubject;

    @Column(name = "kakao_subject", length = 255, unique = true)
    private String kakaoSubject;
    // 연결된 Google 계정의 불변 식별자다.
    @Column(name = "google_subject", length = 255, unique = true)
    private String googleSubject;

    // 계정별 아이디 안내 메일의 발송 요청 시각이다.
    @Column(name = "login_id_mail_requested_at")
    private Instant loginIdMailRequestedAt;

    // 재설정 메일 요청 간격과 현재 유효 토큰을 관리한다.
    @Column(name = "password_reset_requested_at")
    private Instant passwordResetRequestedAt;

    @Column(name = "password_reset_token_hash", length = 255)
    private String passwordResetTokenHash;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // login_id 컬럼에 매핑한다.
    @Column(name = "login_id", nullable = false, unique = true, length = 50)
    private String loginId;

    // password_hash 컬럼에 매핑한다.
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    // name 컬럼에 매핑한다.
    @Column(name = "name", nullable = false, length = 50)
    private String name;

    // birth_date 컬럼에 매핑한다.
    @Column(name = "birth_date")
    private LocalDate birthDate;

    // gender 컬럼에 매핑한다.
    @Column(name = "gender", length = 20)
    private String gender;

    // email 컬럼에 매핑한다.
    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    // 일반 가입은 전화번호를 받고 소셜 가입은 번호 없이 시작한다.
    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    // role 컬럼에 매핑한다.
    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 20)
    private Role role;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // last_login_at 컬럼에 매핑한다.
    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // deleted_at 컬럼에 매핑한다.
    @Column(name = "deleted_at")
    private Instant deletedAt;

    // email_verified_at 컬럼에 매핑한다.
    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    // personal_data_purged_at 컬럼에 매핑한다.
    @Column(name = "personal_data_purged_at")
    private Instant personalDataPurgedAt;
}
