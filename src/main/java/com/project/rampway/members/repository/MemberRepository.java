package com.project.rampway.members.repository;

import com.project.rampway.members.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// members 영속 데이터에 접근한다.
public interface MemberRepository extends JpaRepository<Member, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Member> {
    // 회원 행의 최신 알림 배열에 추가해 동시에 진행한 읽음 처리를 덮어쓰지 않는다.
    @Modifying
    @Query(value = """
            update members
            set notifications = notifications || jsonb_build_array(jsonb_build_object(
                'id', cast(:notificationId as text), 'type', cast(:type as text),
                'title', cast(:title as text), 'createdAt', cast(:createdAt as text), 'readAt', null,
                'targetType', 'RESERVATION', 'targetId', cast(:reservationId as text)))
            where id = :memberId and status = 'ACTIVE' and deleted_at is null
            """, nativeQuery = true)
    int appendReservationNotification(Long memberId, Long reservationId, String notificationId, String createdAt,
                                      String type, String title);

    // 회원과 상태를 먼저 제한하고 접수 시각 내림차순으로 조회한다. 같은 시각이면 나중에 저장한 행이 먼저다.
    @Query(value = """
            select cast(i.payload as text) from members m
            cross join lateral jsonb_array_elements(m.inquiries) with ordinality i(payload, position)
            where m.id = :memberId and (cast(:status as text) is null or i.payload ->> 'status' = :status)
            order by cast(i.payload ->> 'createdAt' as timestamptz) desc nulls last, i.position desc
            """, countQuery = """
            select count(*) from members m cross join lateral jsonb_array_elements(m.inquiries) i(payload)
            where m.id = :memberId and (cast(:status as text) is null or i.payload ->> 'status' = :status)
            """, nativeQuery = true)
    org.springframework.data.domain.Page<String> pageOwnInquiries(Long memberId, String status,
            org.springframework.data.domain.Pageable pageable);

    // 문의 식별자도 회원 범위를 함께 사용한다.
    @Query(value = """
            select cast(i.payload as text) from members m cross join lateral jsonb_array_elements(m.inquiries) i(payload)
            where m.id = :memberId and i.payload ->> 'id' = :entryId
            """, nativeQuery = true)
    Optional<String> findOwnInquiry(Long memberId, String entryId);

    // 미읽음 필터를 적용하고 생성 시각 역순으로 조회한다. 같은 시각이면 나중에 저장한 알림이 먼저다.
    @Query(value = """
            select cast(n.payload as text) from members m
            cross join lateral jsonb_array_elements(m.notifications) with ordinality n(payload, position)
            where m.id = :memberId and (not :unreadOnly or n.payload ->> 'readAt' is null)
            order by cast(n.payload ->> 'createdAt' as timestamptz) desc nulls last, n.position desc
            """, countQuery = """
            select count(*) from members m cross join lateral jsonb_array_elements(m.notifications) n(payload)
            where m.id = :memberId and (not :unreadOnly or n.payload ->> 'readAt' is null)
            """, nativeQuery = true)
    org.springframework.data.domain.Page<String> pageOwnNotifications(Long memberId, boolean unreadOnly,
            org.springframework.data.domain.Pageable pageable);

    // 페이지 필터와 관계없이 전체 미읽음 건수를 센다.
    @Query(value = """
            select count(*) from members m cross join lateral jsonb_array_elements(m.notifications) n(payload)
            where m.id = :memberId and n.payload ->> 'readAt' is null
            """, nativeQuery = true)
    long countUnreadNotifications(Long memberId);

    @Query(value = """
        select n->>'title' from members m cross join lateral jsonb_array_elements(m.notifications) n
        where m.id=:actor and n->>'type' in ('BOARDING_NO_SHOW','BOARDING_REPLAN_READY','BOARDING_REPLAN_FAILED')
          and n->>'readAt' is null order by n->>'createdAt' desc
        """, nativeQuery = true)
    java.util.List<String> findBoardingNotifications(long actor);

    @Modifying
    @Query(value = """
        update members set notifications=notifications || jsonb_build_array(jsonb_build_object(
          'id',cast(:id as text),'type',cast(:type as text),'title',cast(:title as text),
          'createdAt',cast(:at as text),'readAt',null,'targetType','VOYAGE_STOP','targetId',cast(:stop as text)))
        where id=:member and status='ACTIVE' and deleted_at is null
          and not exists(select 1 from jsonb_array_elements(notifications) n where n->>'id'=:id)
        """, nativeQuery = true)
    int appendBoardingNotification(long member,long stop,String id,String type,String title,String at);

    @Modifying
    @Query(value = """
        update members m set notifications=(select jsonb_agg(
          case when n->>'id'=:id then jsonb_set(n,'{readAt}',to_jsonb(cast(:at as text))) else n end order by ord)
          from jsonb_array_elements(m.notifications) with ordinality x(n,ord))
        where exists(select 1 from jsonb_array_elements(m.notifications) n where n->>'id'=:id)
        """, nativeQuery = true)
    int readBoardingNotification(String id,String at);

    // 제공자 식별자로만 기존 연결 회원을 찾는다.
    Optional<Member> findByNaverSubject(String naverSubject);
    Optional<Member> findByKakaoSubject(String kakaoSubject);

    // Google 로그인은 변경할 수 있는 이메일 대신 연결된 식별자를 사용한다.
    Optional<Member> findByGoogleSubject(String googleSubject);

    // 가입 화면에서 로그인 아이디의 사용 가능 여부를 확인한다.
    boolean existsByLoginIdIgnoreCase(String loginId);

    // 발송 시에는 입력 주소 대신 회원의 등록 주소를 사용한다.
    Optional<Member> findByEmailIgnoreCase(String email);

    // 대소문자 구분 없이 로그인 계정을 조회한다.
    Optional<Member> findByLoginIdIgnoreCase(String loginId);

    // 갱신, 로그아웃, 로그인 발급 순서를 계정 행으로 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id")
    Optional<Member> lockById(Long id);

    // 관리자 회원 목록과 집계에 사용하는 공용 조회다.
    java.util.List<Member> findByRoleAndStatus(com.project.rampway.security.Role role, String status);

    long countByStatus(String status);

    @Query(
            """
select m from Member m where (:role is null or m.role = :role)
  and (:status is null or m.status = :status)
  and (lower(m.loginId) like :pattern escape '!' or lower(m.name) like :pattern escape '!'
    or lower(m.email) like :pattern escape '!')
""")
    org.springframework.data.domain.Page<Member> search(com.project.rampway.security.Role role, String status, String pattern, org.springframework.data.domain.Pageable page);
}
