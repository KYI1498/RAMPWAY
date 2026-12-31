package com.project.rampway.members.repository;

import com.project.rampway.members.entity.MemberConsent;
import org.springframework.data.jpa.repository.JpaRepository;

// member_consents 영속 데이터에 접근한다.
public interface MemberConsentRepository extends JpaRepository<MemberConsent, MemberConsent.Key> {
    // 회원의 약관 동의 이력만 페이지 단위로 조회한다.
    org.springframework.data.domain.Page<MemberConsent> findByMemberIdOrderByAgreedAtDescDocumentTypeAscDocumentVersionAsc(
            Long memberId, org.springframework.data.domain.Pageable pageable);

}
