package com.project.rampway.faqs.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.attachments.admin.service.AttachmentService;
import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.faqs.admin.dto.FaqDto;
import com.project.rampway.faqs.entity.Faq;
import com.project.rampway.faqs.repository.FaqRepository;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

// 질문·답변을 등록·변경하고 공개 여부를 is_active에 반영해 조회한다.
@Service("adminFaqService")
@Transactional(readOnly = true)
public class AdminFaqService {
    private final FaqRepository posts;
    private final AttachmentService attachments;

    public AdminFaqService(FaqRepository posts, AttachmentService attachments) {
        this.posts = posts;
        this.attachments = attachments;
    }

    // FAQ를 미삭제·게시 상태·검색어 조건으로 관리자 페이지 조회한다.
    public AdminPage<Map<String, Object>> list(String status, String keyword, int page, int size) {
        String term =
                "%"
                        + keyword.strip()
                                .toLowerCase(Locale.ROOT)
                                .replace("!", "!!")
                                .replace("%", "!%")
                                .replace("_", "!_")
                        + "%";
        Specification<Faq> filter =
                (root, query, cb) ->
                        cb.and(
                                cb.isNull(root.get("deletedAt")),
                                status == null
                                        ? cb.conjunction()
                                        : cb.equal(
                                                root.get("isActive"), "PUBLISHED".equals(status)),
                                cb.like(cb.lower(root.get("question")), term, '!'));
        return AdminPage.from(
                posts.findAll(
                                filter,
                                PageRequest.of(
                                        page,
                                        size,
                                        Sort.by("createdAt")
                                                .descending()
                                                .and(Sort.by("id").descending())))
                        .map(post -> view(post, false)));
    }

    // FAQ 질문·답변과 공개 상태를 조회한다.
    public Map<String, Object> detail(long id) {
        return view(
                posts.findById(id).filter(p -> p.getDeletedAt() == null).orElseThrow(this::missing),
                true);
    }

    // 관리자가 FAQ를 등록하고 작성자를 기록한다.
    @Transactional
    public Map<String, Object> create(long actor, FaqDto.Write input) {
        if (input.question() == null
                || input.question().isBlank()
                || input.answer() == null
                || input.answer().isBlank()) throw invalid();
        var post = Faq.createForAdmin();
        post.setAuthorId(actor);
        apply(post, input);
        return view(posts.saveAndFlush(post), true);
    }

    // 미삭제 FAQ를 잠가 내용·게시 상태를 변경한다.
    @Transactional
    public Map<String, Object> update(long id, FaqDto.Write input) {
        var post =
                posts.findByIdForUpdate(id)
                        .filter(p -> p.getDeletedAt() == null)
                        .orElseThrow(this::missing);
        apply(post, input);
        return view(posts.saveAndFlush(post), true);
    }

    // FAQ를 삭제 상태로 표시해 이후 조회에서 제외한다.
    @Transactional
    public void delete(long id) {
        posts.findByIdForUpdate(id)
                .filter(p -> p.getDeletedAt() == null)
                .orElseThrow(this::missing)
                .setDeletedAt(Instant.now().truncatedTo(MICROS));
    }

    private void apply(Faq post, FaqDto.Write input) {
        if (input.question() != null) {
            if (input.question().isBlank()) throw invalid();
            post.setQuestion(input.question());
        }
        if (input.answer() != null) {
            if (input.answer().isBlank()) throw invalid();
            post.setAnswer(input.answer());
        }
        post.setCategory(
                input.category() == null
                        ? post.getCategory() == null ? "GENERAL" : post.getCategory()
                        : input.category());
        if (input.status() != null) {
            post.setIsActive(input.status() == FaqDto.Status.PUBLISHED);
        }
    }

    private Map<String, Object> view(Faq post, boolean detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("id", post.getId());
        result.put("category", post.getCategory());
        result.put("question", post.getQuestion());
        result.put("status", post.getStatus());
        result.put("authorId", post.getAuthorId());
        result.put("createdAt", post.getCreatedAt());
        result.put("updatedAt", post.getUpdatedAt());
        if (detail) {
            result.put("answer", post.getAnswer());
            result.put("attachments", attachments.list("faqs", post.getId()));
        }
        return result;
    }

    private AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "POST_NOT_FOUND", "게시물을 찾을 수 없습니다.");
    }

    private AdminRequestException invalid() {
        return new AdminRequestException(
                HttpStatus.BAD_REQUEST, "POST_FIELDS_REQUIRED", "제목과 본문을 입력해 주세요.");
    }
}
