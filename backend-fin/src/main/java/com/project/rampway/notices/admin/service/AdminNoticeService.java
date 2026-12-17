package com.project.rampway.notices.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.attachments.admin.service.AttachmentService;
import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.notices.admin.dto.NoticeDto;
import com.project.rampway.notices.entity.Notice;
import com.project.rampway.notices.repository.NoticeRepository;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

// 공지 내용을 등록·변경하고 게시 상태와 삭제 여부에 따라 목록·상세를 조회한다.
@Service("adminNoticeService")
@Transactional(readOnly = true)
public class AdminNoticeService {
    private final NoticeRepository posts;
    private final AttachmentService attachments;

    public AdminNoticeService(NoticeRepository posts, AttachmentService attachments) {
        this.posts = posts;
        this.attachments = attachments;
    }

    // 공지을 미삭제·게시 상태·검색어 조건으로 관리자 페이지 조회한다.
    public AdminPage<Map<String, Object>> list(String status, String keyword, int page, int size) {
        String term =
                "%"
                        + keyword.strip()
                                .toLowerCase(Locale.ROOT)
                                .replace("!", "!!")
                                .replace("%", "!%")
                                .replace("_", "!_")
                        + "%";
        Specification<Notice> filter =
                (root, query, cb) ->
                        cb.and(
                                cb.isNull(root.get("deletedAt")),
                                status == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("status"), status),
                                cb.like(cb.lower(root.get("title")), term, '!'));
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

    // 공지 상세와 연결된 첨부 목록을 조회한다.
    public Map<String, Object> detail(long id) {
        return view(
                posts.findById(id).filter(p -> p.getDeletedAt() == null).orElseThrow(this::missing),
                true);
    }

    // 관리자가 공지을 등록하고 작성자를 기록한다.
    @Transactional
    public Map<String, Object> create(long actor, NoticeDto.Write input) {
        if (input.title() == null
                || input.title().isBlank()
                || input.content() == null
                || input.content().isBlank()) throw invalid();
        var post = Notice.createForAdmin();
        post.setAuthorId(actor);
        apply(post, input);
        return view(posts.saveAndFlush(post), true);
    }

    // 미삭제 공지을 잠가 내용·게시 상태를 변경한다.
    @Transactional
    public Map<String, Object> update(long id, NoticeDto.Write input) {
        var post =
                posts.findByIdForUpdate(id)
                        .filter(p -> p.getDeletedAt() == null)
                        .orElseThrow(this::missing);
        apply(post, input);
        return view(posts.saveAndFlush(post), true);
    }

    // 공지을 삭제 상태로 표시해 이후 조회에서 제외한다.
    @Transactional
    public void delete(long id) {
        posts.findByIdForUpdate(id)
                .filter(p -> p.getDeletedAt() == null)
                .orElseThrow(this::missing)
                .setDeletedAt(Instant.now().truncatedTo(MICROS));
    }

    private void apply(Notice post, NoticeDto.Write input) {
        if (input.title() != null) {
            if (input.title().isBlank()) throw invalid();
            post.setTitle(input.title());
        }
        if (input.content() != null) {
            if (input.content().isBlank()) throw invalid();
            post.setContent(input.content());
        }
        post.setCategory(
                input.category() == null
                        ? post.getCategory() == null ? "GENERAL" : post.getCategory()
                        : input.category());
        String status =
                input.status() == null
                        ? post.getId() == null ? "DRAFT" : post.getStatus()
                        : input.status().name();
        post.setStatus(status);
        if ("PUBLISHED".equals(status) && post.getPublishedAt() == null)
            post.setPublishedAt(Instant.now().truncatedTo(MICROS));
    }

    private Map<String, Object> view(Notice post, boolean detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("id", post.getId());
        result.put("category", post.getCategory());
        result.put("title", post.getTitle());
        result.put("status", post.getStatus());
        result.put("authorId", post.getAuthorId());
        result.put("createdAt", post.getCreatedAt());
        result.put("updatedAt", post.getUpdatedAt());
        if (detail) {
            result.put("content", post.getContent());
            result.put("attachments", attachments.list("notices", post.getId()));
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
