package com.project.rampway.faqs.entity;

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

// faqs 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "faqs")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Faq {
    // JPA가 DB에서 엔티티를 읽을 때 사용하는 기본 생성자다.
    protected Faq() {}

    // 신규 엔티티를 생성할 때 필수 입력과 초기 상태를 함께 설정한다.
    public Faq(Long authorId, String category, String question, String answer, int displayOrder) {
        if (displayOrder < 0) {
            throw new IllegalArgumentException("표시 순서는 0 이상이어야 합니다.");
        }
        this.authorId = authorId;
        this.category = category;
        this.question = question;
        this.answer = answer;
        this.displayOrder = displayOrder;
        this.isActive = true;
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

    // question 컬럼에 매핑한다.
    @Column(name = "question", nullable = false, length = 255)
    private String question;

    // answer 컬럼에 매핑한다.
    @Column(name = "answer", nullable = false, columnDefinition = "text")
    private String answer;

    // display_order 컬럼에 매핑한다.
    @Column(name = "display_order")
    private Integer displayOrder;

    // is_active 컬럼에 매핑한다.
    @Column(name = "is_active")
    private Boolean isActive;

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

    public void setQuestion(String question) {
        this.question = question;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public void setDisplayOrder(Integer displayOrder) {
        this.displayOrder = displayOrder;
    }

    public void setIsActive(Boolean isActive) {
        this.isActive = isActive;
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

    public void setStatus(String status) {
        isActive = "PUBLISHED".equals(status);
    }

    // 관리자 API의 공개 상태를 기존 활성 여부에서 계산한다.
    public String getStatus() {
        return Boolean.TRUE.equals(isActive) ? "PUBLISHED" : "HIDDEN";
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Faq createForAdmin() {
        var entity = new Faq();
        entity.displayOrder = 0;
        entity.isActive = true;
        return entity;
    }
}
