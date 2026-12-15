package com.project.rampway.social;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/** 회원 행에 저장된 소셜 로그인 연결을 읽고 외부 계정의 중복 연결을 검증합니다. */
@Repository
class SocialAccountRepository {
    private final JdbcClient jdbc;

    SocialAccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Long> findMemberId(SocialProvider provider, String subject) {
        return jdbc.sql("""
                select member_id from rampway_social_accounts_records
                where provider = :provider and provider_subject = :subject
                """).param("provider", provider.name()).param("subject", subject).query(Long.class).optional();
    }

    boolean existsByMemberIdAndProvider(Long memberId, SocialProvider provider) {
        return jdbc.sql("""
                select exists (select 1 from rampway_social_accounts_records where member_id = :id and provider = :provider)
                """).param("id", memberId).param("provider", provider.name()).query(Boolean.class).single();
    }

    void insert(Long memberId, SocialProvider provider, String subject) {
        jdbc.sql("""
                insert into rampway_social_accounts_records (member_id, provider, provider_subject)
                values (:id, :provider, :subject)
                """).param("id", memberId).param("provider", provider.name()).param("subject", subject).update();
    }
}
