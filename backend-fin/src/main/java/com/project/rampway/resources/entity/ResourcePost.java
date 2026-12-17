package com.project.rampway.resources.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// resources 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "resources")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class ResourcePost {
    // JPA가 DB에서 엔티티를 읽을 때 사용하는 기본 생성자다.
    protected ResourcePost() {}

    // 신규 엔티티를 생성할 때 필수 입력과 초기 상태를 함께 설정한다.
    public ResourcePost(Long authorId, String category, String title, String content) {
        this.authorId = authorId;
        this.category = category;
        this.title = title;
        this.content = content;
        this.viewCount = 0;
        this.downloadCount = 0;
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

    // category 컬럼에 매핑한다.
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    // title 컬럼에 매핑한다.
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    // content 컬럼에 매핑한다.
    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    // view_count 컬럼에 매핑한다.
    @Column(name = "view_count")
    private Integer viewCount;

    // download_count 컬럼에 매핑한다.
    @Column(name = "download_count")
    private Integer downloadCount;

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

    public void setCategory(String category) {
        this.category = category;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public void setViewCount(Integer viewCount) {
        this.viewCount = viewCount;
    }

    public void setDownloadCount(Integer downloadCount) {
        this.downloadCount = downloadCount;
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
    public static ResourcePost createForAdmin() {
        var entity = new ResourcePost();
        entity.viewCount = 0;
        entity.downloadCount = 0;
        entity.status = "DRAFT";
        return entity;
    }
}
