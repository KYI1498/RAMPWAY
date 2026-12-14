package com.project.rampway.member.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;


import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 회원의 연락처·권한·상태와 비밀번호 재설정에 필요한 값을 관리합니다. */
@Entity
@Table(name = "members")
public class RampwayMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false, length = 50)
    private String loginId;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String password;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "phone_number", nullable = false, length = 20)
    private String tel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberRole role = MemberRole.USER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberStatus status = MemberStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "login_id_mail_requested_at")
    private Instant loginIdMailRequestedAt;

    @Column(name = "password_mail_requested_at")
    private Instant passwordMailRequestedAt;

    @Column(name = "password_reset_token_hash", length = 64)
    private String passwordResetTokenHash;

    @Column(name = "password_reset_expires_at")
    private Instant passwordResetExpiresAt;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    public long getTokenVersion() {
        return tokenVersion;
    }

    protected RampwayMember() {
    }

    public RampwayMember(String loginId, String name, String password, String email,
                  String tel) {
        this.loginId = loginId;
        this.name = name;
        this.password = password;
        this.email = email;
        this.tel = tel;

    }

    public void updateContact(String name, String phoneNumber) {
        this.name = name;
        this.tel = phoneNumber;
    }

    public void changeRole(MemberRole role) {
        this.role = role;
        tokenVersion++;
    }

    public void changeStatus(MemberStatus status) {
        this.status = status;
        tokenVersion++;
        if (status == MemberStatus.SUSPENDED) {
            passwordResetTokenHash = null;
            passwordResetExpiresAt = null;
        }
    }

    public boolean reserveLoginIdMail(Instant now, Instant cutoff) {
        if (loginIdMailRequestedAt != null && loginIdMailRequestedAt.isAfter(cutoff)) {
            return false;
        }
        loginIdMailRequestedAt = now;
        return true;
    }

    public boolean reservePasswordMail(Instant now, Instant cutoff) {
        if (passwordMailRequestedAt != null && passwordMailRequestedAt.isAfter(cutoff)) {
            return false;
        }
        passwordMailRequestedAt = now;
        return true;
    }

    public void issuePasswordReset(String tokenHash, Instant expiresAt) {
        passwordResetTokenHash = tokenHash;
        passwordResetExpiresAt = expiresAt;
    }

    public boolean hasValidPasswordReset(Instant now) {
        return passwordResetExpiresAt != null && passwordResetExpiresAt.isAfter(now);
    }

    public void usePasswordReset(String passwordHash) {
        password = passwordHash;
        tokenVersion++;
        passwordResetTokenHash = null;
        passwordResetExpiresAt = null;
    }

    @PrePersist
    private void prePersist() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    private void preUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getLoginId() {
        return loginId;
    }

    public String getName() {
        return name;
    }

    public String getPasswordHash() {
        return password;
    }

    public String getEmail() {
        return email;
    }

    public String getTel() {
        return tel;
    }

    public LocalDateTime getCreatedAt() {
        return LocalDateTime.ofInstant(createdAt, ZoneId.systemDefault());
    }

    public MemberStatus getStatus() {
        return status;
    }

    public MemberRole getRole() {
        return role;
    }
}
