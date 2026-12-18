package com.project.rampway.social;

import com.project.rampway.member.domain.RampwayMember;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Rampway 회원과 외부 소셜 계정의 연결을 저장합니다. */
@Entity
@Table(name = "rampway_social_accounts", uniqueConstraints = {
        @UniqueConstraint(name = "uk_rampway_social_identity", columnNames = {"provider", "provider_subject"}),
        @UniqueConstraint(name = "uk_rampway_social_member_provider", columnNames = {"member_id", "provider"})
})
class SocialAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SocialProvider provider;

    @Column(name = "provider_subject", nullable = false, length = 255)
    private String providerSubject;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private RampwayMember member;

    protected SocialAccount() {
    }

    SocialAccount(SocialProvider provider, String providerSubject, RampwayMember member) {
        this.provider = provider;
        this.providerSubject = providerSubject;
        this.member = member;
    }

    RampwayMember member() {
        return member;
    }
}
