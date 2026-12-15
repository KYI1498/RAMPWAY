package com.project.rampway.siteadmin.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.service.AdminNotifications;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.service.GuestAccess;
import com.project.rampway.siteadmin.domain.SiteBoard;
import com.project.rampway.siteadmin.repository.SiteAdminQueries;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.Authentication;

/** 공개 게시판 조회와 관리자 게시물·첨부·문의 처리를 제공합니다. */
@RestController
public class SiteContentController {
    private static final long MAX_ATTACHMENT_BYTES = 1_048_576;
    private final SiteAdminQueries queries;
    private final JdbcClient jdbc;
    private final GuestAccess guests;
    private final AdminNotifications notifications;

    SiteContentController(SiteAdminQueries queries, JdbcClient jdbc, GuestAccess guests, AdminNotifications notifications) {
        this.queries = queries;
        this.jdbc = jdbc;
        this.guests = guests;
        this.notifications = notifications;
    }

    /** 공개 사용자는 게시 상태의 글을, 담당 관리자는 상태별 게시물을 조회합니다. */
    @GetMapping("/api/{board:notices|faqs|resources}")
    public ResponseEntity<AdminPage<Map<String, Object>>> posts(@PathVariable String board, Authentication actor,
            @RequestParam(required = false) PostStatus status, @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        String filter = staff(actor) ? (status == null ? null : status.name()) : "PUBLISHED";
        return SiteAdminController.noStore(queries.posts(SiteBoard.from(board), filter, keyword, page, size));
    }

    /** 게시물 상세와 접근할 수 있는 첨부 목록을 조회합니다. */
    @GetMapping("/api/{board:notices|faqs|resources}/{id}")
    public ResponseEntity<Map<String, Object>> post(@PathVariable String board, @PathVariable @Positive long id, Authentication actor) {
        return SiteAdminController.noStore(queries.post(SiteBoard.from(board), id, !staff(actor)));
    }

    /** 보드 유형에 맞는 입력으로 게시물을 생성합니다. */
    @PostMapping("/api/{board:notices|faqs|resources}")
    @Transactional
    public ResponseEntity<Map<String, Object>> create(@PathVariable String board, @Valid @RequestBody PostWrite input, Principal actor) {
        SiteBoard kind = SiteBoard.from(board);
        String title = kind == SiteBoard.FAQS ? input.question() : input.title();
        String content = kind == SiteBoard.FAQS ? input.answer() : input.content();
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "POST_FIELDS_REQUIRED", "제목, 본문, 상태를 입력해 주세요.");
        }
        String status = input.status() == null ? "DRAFT" : input.status().name();
        String statusFields = kind == SiteBoard.FAQS ? "site_status, is_active" : "status, published_at";
        String statusValues = kind == SiteBoard.FAQS ? ":status, (:status = 'PUBLISHED')"
                : ":status, case when :status = 'PUBLISHED' then clock_timestamp() end";
        long id = jdbc.sql("""
                insert into %s(author_id, category, %s, %s, %s) values (:actor, :category, :title, :content, %s) returning id
                """.formatted(kind.table, kind.title, kind.content, statusFields, statusValues))
                .param("actor", Long.parseLong(actor.getName())).param("category", input.category() == null ? "GENERAL" : input.category())
                .param("title", title).param("content", content).param("status", status).query(Long.class).single();
        return ResponseEntity.status(HttpStatus.CREATED).body(queries.post(kind, id, false));
    }

    /** 보드 유형에 맞게 제공된 게시물 항목을 수정합니다. */
    @PatchMapping("/api/{board:notices|faqs|resources}/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> update(@PathVariable String board, @PathVariable @Positive long id,
            @Valid @RequestBody PostWrite input) {
        SiteBoard kind = SiteBoard.from(board);
        String statusUpdate = kind == SiteBoard.FAQS ? """
                site_status = coalesce(:status, site_status),
                is_active = coalesce(cast(:status as text) = 'PUBLISHED', is_active)
                """ : """
                status = coalesce(:status, status),
                published_at = case when cast(:status as text) = 'PUBLISHED' then coalesce(published_at, clock_timestamp()) else published_at end
                """;
        requireChanged(jdbc.sql("""
                update %s set %s = coalesce(:title, %s), %s = coalesce(:content, %s),
                    category = coalesce(:category, category), %s, updated_at = clock_timestamp()
                where id = :id and deleted_at is null
                """.formatted(kind.table, kind.title, kind.title, kind.content, kind.content, statusUpdate))
                .param("id", id).param("title", kind == SiteBoard.FAQS ? input.question() : input.title())
                .param("content", kind == SiteBoard.FAQS ? input.answer() : input.content()).param("category", input.category())
                .param("status", input.status() == null ? null : input.status().name()).update());
        return SiteAdminController.noStore(queries.post(kind, id, false));
    }

    /** 게시물의 삭제 시각을 기록해 조회에서 숨깁니다. */
    @DeleteMapping("/api/{board:notices|faqs|resources}/{id}")
    public ResponseEntity<Void> delete(@PathVariable String board, @PathVariable @Positive long id) {
        requireChanged(jdbc.sql("update " + SiteBoard.from(board).table + " set deleted_at = clock_timestamp() where id = :id and deleted_at is null")
                .param("id", id).update());
        return ResponseEntity.noContent().build();
    }

    /** 선택한 게시물 한 건에 첨부파일을 연결합니다. */
    @PostMapping(path = "/api/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> upload(@RequestParam(required = false) @Positive Long noticeId,
            @RequestParam(required = false) @Positive Long faqId, @RequestParam(required = false) @Positive Long resourceId,
            @RequestParam("file") MultipartFile file, Principal actor) throws IOException {
        if (java.util.stream.Stream.of(noticeId, faqId, resourceId).filter(java.util.Objects::nonNull).count() != 1) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_ATTACHMENT_TARGET", "첨부할 게시물을 하나 지정해 주세요.");
        }
        SiteBoard board = noticeId != null ? SiteBoard.NOTICES : faqId != null ? SiteBoard.FAQS : SiteBoard.RESOURCES;
        long id = noticeId != null ? noticeId : faqId != null ? faqId : resourceId;
        String name = file.getOriginalFilename();
        if (file.isEmpty() || file.getSize() > MAX_ATTACHMENT_BYTES || name == null
                || name.isBlank() || name.length() > 255 || name.matches(".*[/\\\\].*")
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_ATTACHMENT", "파일 이름과 크기(최대 1 MiB)를 확인해 주세요.");
        }
        byte[] data = file.getBytes();
        var result = queries.row("""
                insert into attachments (%s, uploader_id, original_name, stored_name, storage_path, mime_type, file_size, file_data)
                select id, :actor, :name, :stored, 'database:' || :stored, 'application/octet-stream', :size, :data
                from %s where id = :id and deleted_at is null
                returning id, original_name as "fileName", file_size as "sizeBytes", mime_type as "contentType"
                """.formatted(board.attachmentParent, board.table),
                Map.of("id", id, "name", name, "data", data, "size", data.length,
                        "actor", Long.parseLong(actor.getName()), "stored", UUID.randomUUID().toString()));
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    /** 연결된 게시물의 공개 여부와 관리자 권한을 확인한 뒤 파일을 반환합니다. */
    @GetMapping("/api/attachments/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable @Positive long id, Authentication actor) {
        var file = queries.row("""
                select a.file_data, a.original_name from attachments a
                left join notices n on n.id = a.notice_id and n.deleted_at is null
                left join faqs f on f.id = a.faq_id and f.deleted_at is null
                left join resources r on r.id = a.resource_id and r.deleted_at is null
                where a.id = :id and a.deleted_at is null and a.file_data is not null
                and ((n.id is not null and (:staff or n.status = 'PUBLISHED'))
                    or (f.id is not null and (:staff or coalesce(f.site_status, case when f.is_active then 'PUBLISHED' else 'HIDDEN' end) = 'PUBLISHED'))
                    or (r.id is not null and (:staff or r.status = 'PUBLISHED')))
                """, Map.of("id", id, "staff", staff(actor)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename((String) file.get("original_name"), StandardCharsets.UTF_8).build().toString())
                .body((byte[]) file.get("file_data"));
    }

    /** 첨부파일의 삭제 시각을 기록합니다. */
    @DeleteMapping("/api/attachments/{id}")
    public ResponseEntity<Void> deleteFile(@PathVariable @Positive long id) {
        requireChanged(jdbc.sql("update attachments set deleted_at = clock_timestamp() where id = :id and deleted_at is null")
                .param("id", id).update());
        return ResponseEntity.noContent().build();
    }

    /** 사이트 관리자에게 문의 상태·회원·제목으로 필터링한 목록을 제공합니다. */
    @GetMapping("/api/admin/inquiries")
    public ResponseEntity<AdminPage<Map<String, Object>>> inquiries(@RequestParam(required = false) InquiryStatus status,
            @RequestParam(required = false) @Positive Long memberId, @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return SiteAdminController.noStore(queries.inquiries(status == null ? null : status.name(), memberId, keyword, page, size));
    }

    /** 로그인한 회원 명의로 문의를 접수합니다. */
    @PostMapping("/api/inquiries")
    @Transactional
    public ResponseEntity<Map<String, Object>> submitInquiry(@Valid @RequestBody InquiryWrite input, Principal actor) {
        long id = jdbc.sql("""
                insert into site_inquiries_records(member_id, title, body) values (:actor, :title, :body) returning id
                """).param("actor", Long.parseLong(actor.getName())).param("title", input.title())
                .param("body", input.body()).query(Long.class).single();
        notifications.send(AdminNotifications.Event.INQUIRY_RECEIVED, id, null);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(queries.inquiry(id));
    }

    /** 예약 소유권을 확인한 뒤 취소 요청을 접수하며, 같은 대기 요청을 재사용합니다. */
    @PostMapping("/api/reservations/{id}/cancellation-requests")
    @Transactional
    public ResponseEntity<Map<String, Object>> requestCancellation(@PathVariable @Positive long id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody CancellationWrite input, Authentication actor) {
        if (actor != null && actor.getAuthorities().stream().anyMatch(a -> "ROLE_USER".equals(a.getAuthority()))) {
            queries.row("select id from reservations where id = :id and member_id = :memberId for update",
                    Map.of("id", id, "memberId", Long.parseLong(actor.getName())));
        } else {
            try {
                guests.requireReservation(guests.manage(authorization), id);
            } catch (GuestVerificationException failure) {
                throw new AdminRequestException(failure.status(), failure.code(), "예약 인증 또는 예약 번호를 확인해 주세요.");
            }
            queries.row("select id from reservations where id = :id and booker_type = 'GUEST' for update", Map.of("id", id));
        }
        var reservation = queries.row("select status from reservations where id = :id", Map.of("id", id));
        if (!java.util.Set.of("PENDING", "CONFIRMED", "PARTIALLY_CANCELLED").contains(reservation.get("status"))) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "RESERVATION_NOT_CANCELLABLE", "현재 예약 상태에서는 취소를 요청할 수 없습니다.");
        }
        var result = jdbc.sql("""
                insert into site_cancellation_requests_records(reservation_id, reason) values (:id, :reason)
                """).param("id", id).param("reason", input.reason()).update();
        var request = queries.row("""
                select id, reservation_id as "reservationId", status, reason, requested_at as "requestedAt"
                from site_cancellation_requests_records where reservation_id = :id and status = 'REQUESTED'
                """, Map.of("id", id));
        if (result == 1) {
            notifications.send(AdminNotifications.Event.CANCELLATION_REQUESTED,
                    ((Number) request.get("id")).longValue(), null);
        }
        return ResponseEntity.status(result == 1 ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(request);
    }

    /** 문의 본문과 답변을 함께 조회합니다. */
    @GetMapping("/api/admin/inquiries/{id}")
    public ResponseEntity<Map<String, Object>> inquiry(@PathVariable @Positive long id) {
        return SiteAdminController.noStore(queries.inquiry(id));
    }

    /** 아직 답변이 없는 문의에만 답변을 기록합니다. */
    @PostMapping("/api/admin/inquiries/{id}/answer")
    @Transactional
    public ResponseEntity<Map<String, Object>> answer(@PathVariable @Positive long id, @Valid @RequestBody AnswerWrite input,
                                                       Principal actor) {
        var recipient = jdbc.sql("""
                update site_inquiries_records set answer_body = :body, answered_at = clock_timestamp(), answered_by = :actor
                where id = :id and answered_at is null
                returning member_id
                """).param("id", id).param("body", input.body()).param("actor", Long.parseLong(actor.getName()))
                .query(Long.class).optional();
        var result = queries.inquiry(id);
        if (recipient.isEmpty()) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "INQUIRY_ALREADY_ANSWERED", "이미 답변한 문의입니다.");
        }
        notifications.sendToMember(AdminNotifications.MemberEvent.INQUIRY_ANSWERED, id, recipient.get());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(result);
    }

    /** 첫 답변 정보와 상태는 보존하고 답변 본문을 수정합니다. */
    @PatchMapping("/api/admin/inquiries/{id}/answer")
    @Transactional
    public ResponseEntity<Map<String, Object>> editAnswer(@PathVariable @Positive long id,
                                                           @Valid @RequestBody AnswerWrite input) {
        int changed = jdbc.sql("""
                update site_inquiries_records set answer_body = :body
                where id = :id and answered_at is not null
                """).param("id", id).param("body", input.body()).update();
        var result = queries.inquiry(id);
        if (changed == 0) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "INQUIRY_NOT_ANSWERED", "아직 답변이 등록되지 않은 문의입니다.");
        }
        return SiteAdminController.noStore(result);
    }

    private void requireChanged(int changed) {
        if (changed == 0) {
            throw new AdminRequestException(HttpStatus.NOT_FOUND, "NOT_FOUND", "대상을 찾을 수 없습니다.");
        }
    }

    private boolean staff(Authentication actor) {
        return actor != null && actor.getAuthorities().stream().anyMatch(a ->
                "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    enum PostStatus { DRAFT, PUBLISHED, HIDDEN }
    enum InquiryStatus { RECEIVED, ANSWERED, UNANSWERED }
    public record PostWrite(@Size(min = 1, max = 200) String title, @Size(min = 1, max = 50000) String content,
                            @Size(min = 1, max = 255) String question, @Size(min = 1, max = 50000) String answer,
                            @Size(min = 1, max = 30) String category, PostStatus status) {}
    public record AnswerWrite(@NotBlank @Size(max = 10000) String body) {}
    public record InquiryWrite(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 10000) String body) {}
    public record CancellationWrite(@NotBlank @Size(max = 200) String reason) {}
}
