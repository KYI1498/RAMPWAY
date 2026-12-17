package com.project.rampway.attachments.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import com.project.rampway.notices.entity.Notice;
import com.project.rampway.resources.entity.ResourcePost;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// attachments 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "attachments")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Attachment {
    // JPA가 DB에서 엔티티를 읽을 때 사용하는 기본 생성자다.
    protected Attachment() {}

    // 신규 엔티티를 생성할 때 필수 입력과 초기 상태를 함께 설정한다.
    public Attachment(Long uploaderId, Long noticeId, Long resourceId, String originalName,
                      String storedName, String storagePath, String mimeType, long fileSize, int displayOrder) {
        if ((noticeId == null) == (resourceId == null)) {
            throw new IllegalArgumentException("첨부파일의 게시글은 한 곳만 지정해야 합니다.");
        }
        if (fileSize <= 0 || displayOrder < 0) {
            throw new IllegalArgumentException("파일 크기와 표시 순서를 확인해 주세요.");
        }
        this.uploaderId = uploaderId;
        this.noticeId = noticeId;
        this.resourceId = resourceId;
        this.originalName = originalName;
        this.storedName = storedName;
        this.storagePath = storagePath;
        this.mimeType = mimeType;
        this.fileSize = fileSize;
        this.displayOrder = displayOrder;
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // uploader_id 컬럼에 매핑한다.
    @Column(name = "uploader_id", nullable = false)
    private Long uploaderId;

    // uploader_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploader_id", insertable = false, updatable = false)
    private Member uploaderIdReference;

    // notice_id 컬럼에 매핑한다.
    @Column(name = "notice_id")
    private Long noticeId;

    // notice_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "notice_id", insertable = false, updatable = false)
    private Notice noticeIdReference;

    // resource_id 컬럼에 매핑한다.
    @Column(name = "resource_id")
    private Long resourceId;

    // resource_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resource_id", insertable = false, updatable = false)
    private ResourcePost resourceIdReference;

    // original_name 컬럼에 매핑한다.
    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    // stored_name 컬럼에 매핑한다.
    @Column(name = "stored_name", nullable = false, length = 255)
    private String storedName;

    // storage_path 컬럼에 매핑한다.
    @Column(name = "storage_path", nullable = false, columnDefinition = "text")
    private String storagePath;

    // mime_type 컬럼에 매핑한다.
    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    // file_size 컬럼에 매핑한다.
    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    // 공지 및 자료실 첨부별 다운로드 허용 횟수를 기록한다.
    @Column(name = "download_count", nullable = false)
    private long downloadCount;

    // display_order 컬럼에 매핑한다.
    @Column(name = "display_order")
    private Integer displayOrder;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // deleted_at 컬럼에 매핑한다.
    @Column(name = "deleted_at")
    private Instant deletedAt;

    public void setId(Long id) {
        this.id = id;
    }

    public void setUploaderId(Long uploaderId) {
        this.uploaderId = uploaderId;
    }

    public void setNoticeId(Long noticeId) {
        this.noticeId = noticeId;
    }

    public void setResourceId(Long resourceId) {
        this.resourceId = resourceId;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public void setStoredName(String storedName) {
        this.storedName = storedName;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public void setDownloadCount(Long downloadCount) {
        this.downloadCount = downloadCount;
    }

    public void setDisplayOrder(Integer displayOrder) {
        this.displayOrder = displayOrder;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Attachment createForAdmin() {
        var entity = new Attachment();
        entity.downloadCount = 0L;
        entity.displayOrder = 0;
        return entity;
    }
}
