package com.project.rampway.members.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.io.Serializable;

// member_consents 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "member_consents")
@DynamicInsert
@Getter
@IdClass(MemberConsent.Key.class)
public class MemberConsent {
    // JPA가 약관 동의를 읽을 때 사용하는 기본 생성자다.
    protected MemberConsent() {}

    // 약관 동의의 복합 키와 동의 시각을 함께 기록한다.
    public MemberConsent(Long memberId, String documentType, String documentVersion, Instant agreedAt) {
        this.memberId = memberId;
        this.documentType = documentType;
        this.documentVersion = documentVersion;
        this.agreedAt = agreedAt;
    }

    // member_id 컬럼에 매핑한다.
    @Id
    @Column(name = "member_id", nullable = false)
    private Long memberId;

    // member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", insertable = false, updatable = false)
    private Member memberIdReference;

    // document_type 컬럼에 매핑한다.
    @Id
    @Column(name = "document_type", nullable = false, length = 20)
    private String documentType;

    // document_version 컬럼에 매핑한다.
    @Id
    @Column(name = "document_version", nullable = false, length = 50)
    private String documentVersion;

    // agreed_at 컬럼에 매핑한다.
    @Column(name = "agreed_at")
    private Instant agreedAt;

    // SQL에 선언된 복합 기본 키의 구성이다.
    public record Key(Long memberId, String documentType, String documentVersion) implements Serializable {}
}
