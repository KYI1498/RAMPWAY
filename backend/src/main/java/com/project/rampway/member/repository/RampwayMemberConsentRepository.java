package com.project.rampway.member.repository;

import com.project.rampway.member.domain.MemberConsent;
import org.springframework.data.jpa.repository.JpaRepository;

/** 회원별 약관 동의 이력을 저장합니다. */
public interface RampwayMemberConsentRepository extends JpaRepository<MemberConsent, MemberConsent.Key> {
}
