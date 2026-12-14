package com.project.rampway.member.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;

/** 회원이 동의한 약관 종류·버전·시각을 기록합니다. */
@Entity
@Table(name = "member_consents")
@IdClass(MemberConsent.Key.class)
public class MemberConsent {

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private RampwayMember member;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 20)
    private DocumentType documentType;

    @Id
    @Column(name = "document_version", nullable = false, length = 50)
    private String documentVersion;

    @Column(name = "agreed_at", nullable = false)
    private Instant agreedAt;

    protected MemberConsent() {
    }

    public MemberConsent(RampwayMember member, DocumentType documentType, String documentVersion, Instant agreedAt) {
        this.member = member;
        this.documentType = documentType;
        this.documentVersion = documentVersion;
        this.agreedAt = agreedAt;
    }

    public enum DocumentType {
        TERMS, PRIVACY
    }

    public record Key(Long member, DocumentType documentType, String documentVersion) implements Serializable {
    }
}
