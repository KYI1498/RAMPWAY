package com.project.rampway.attachments.repository;

import com.project.rampway.attachments.entity.Attachment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// attachments 영속 데이터에 접근한다.
public interface AttachmentRepository extends JpaRepository<Attachment, Long>, JpaSpecificationExecutor<Attachment> {
    // 첨부와 부모 게시글 모두 삭제되지 않았고, 부모의 공개 게시 시각이 지난 경우만 허용한다.
    String PUBLIC_ATTACHMENT = """
            where a.id = :id and a.deletedAt is null and (
                exists (select r.id from ResourcePost r where r.id = a.resourceId
                        and r.deletedAt is null and r.status = 'PUBLISHED' and r.publishedAt <= :now)
                or exists (select n.id from Notice n where n.id = a.noticeId
                           and n.deletedAt is null and n.status = 'PUBLISHED' and n.publishedAt <= :now)
            )
            """;

    @Query("select a from Attachment a " + PUBLIC_ATTACHMENT)
    Optional<Attachment> findPublicDownload(Long id, Instant now);

    // 파일이 다운로드 가능한 상태임을 확인한 뒤 동일한 공개 조건으로 횟수를 올린다.
    @Modifying
    @Query("update Attachment a set a.downloadCount = a.downloadCount + 1 " + PUBLIC_ATTACHMENT)
    int incrementPublicDownloadCount(Long id, Instant now);

    // 공개 여부가 확인된 게시글의 삭제되지 않은 첨부를 정렬한다.
    java.util.List<Attachment> findByResourceIdAndDeletedAtIsNullOrderByDisplayOrderAscIdAsc(Long resourceId);
    boolean existsByResourceIdAndDeletedAtIsNull(Long resourceId);

    // 현재 페이지에 있는 자료 중 삭제되지 않은 첨부가 하나라도 있는 자료 ID만 가져온다.
    @Query("select distinct a.resourceId from Attachment a where a.resourceId in :resourceIds and a.deletedAt is null")
    Set<Long> findResourceIdsWithAttachments(Collection<Long> resourceIds);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Attachment e where e.id = :id")
    Optional<Attachment> findByIdForUpdate(@Param("id") Long id);
}
