package com.project.rampway.social;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** 공급자 식별값과 회원 ID로 연결된 소셜 계정을 조회합니다. */
interface SocialAccountRepository extends JpaRepository<SocialAccount, Long> {

    Optional<SocialAccount> findByProviderAndProviderSubject(SocialProvider provider, String subject);

    boolean existsByMemberIdAndProvider(Long memberId, SocialProvider provider);
}
