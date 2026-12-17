package com.project.rampway.notices.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import com.project.rampway.voyages.entity.Voyage;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// notices 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "notices")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Notice {
    // JPA가 DB에서 엔티티를 읽을 때 사용하는 기본 생성자다.
    protected Notice() {}

    // 신규 엔티티를 생성할 때 필수 입력과 초기 상태를 함께 설정한다.
    public Notice(Long authorId, Long voyageId, String category, String title, String content, boolean pinned) {
        this.authorId = authorId;
        this.voyageId = voyageId;
        this.category = category == null ? "GENERAL" : category;
        this.title = title;
        this.content = content;
        this.isPinned = pinned;
        this.viewCount = 0;
        this.status = "DRAFT";
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // author_id 컬럼에 매핑한다.
    @Column(name = "author_id", nullable = false)
    private Long authorId;

    // author_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", insertable = false, updatable = false)
    private Member authorIdReference;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id")
    private Long voyageId;

    // voyage_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_id", insertable = false, updatable = false)
    private Voyage voyageIdReference;

    // category 컬럼에 매핑한다.
    @Column(name = "category", length = 30)
    private String category;

    // title 컬럼에 매핑한다.
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    // content 컬럼에 매핑한다.
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    // is_pinned 컬럼에 매핑한다.
    @Column(name = "is_pinned")
    private Boolean isPinned;

    // view_count 컬럼에 매핑한다.
    @Column(name = "view_count")
    private Integer viewCount;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // published_at 컬럼에 매핑한다.
    @Column(name = "published_at")
    private Instant publishedAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // deleted_at 컬럼에 매핑한다.
    @Column(name = "deleted_at")
    private Instant deletedAt;

    public void setId(Long id) {
        this.id = id;
    }

    public void setAuthorId(Long authorId) {
        this.authorId = authorId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public void setIsPinned(Boolean isPinned) {
        this.isPinned = isPinned;
    }

    public void setViewCount(Integer viewCount) {
        this.viewCount = viewCount;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Notice createForAdmin() {
        var entity = new Notice();
        entity.category = "GENERAL";
        entity.isPinned = false;
        entity.viewCount = 0;
        entity.status = "DRAFT";
        return entity;
    }
}
