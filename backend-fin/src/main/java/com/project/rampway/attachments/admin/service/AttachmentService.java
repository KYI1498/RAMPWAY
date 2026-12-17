package com.project.rampway.attachments.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.attachments.entity.Attachment;
import com.project.rampway.attachments.repository.AttachmentRepository;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.notices.repository.NoticeRepository;
import com.project.rampway.resources.repository.ResourcePostRepository;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.*;

// 공지·자료실에 첨부파일을 연결하고 파일 경로·크기·게시물 권한을 확인해 업로드와 다운로드를 처리한다.
@Service
@Transactional(readOnly = true)
public class AttachmentService {
    private final AttachmentRepository attachments;
    private final NoticeRepository notices;
    private final ResourcePostRepository resources;
    private final java.nio.file.Path directory;

    public AttachmentService(
            AttachmentRepository attachments,
            NoticeRepository notices,
            ResourcePostRepository resources,
            @org.springframework.beans.factory.annotation.Value(
                            "${rampway.attachments.directory:uploads/attachments}")
                    String directory) {
        this.attachments = attachments;
        this.notices = notices;
        this.resources = resources;
        this.directory = java.nio.file.Path.of(directory).toAbsolutePath().normalize();
    }

    // 공지·자료실의 미삭제 첨부 메타데이터를 조회한다.
    // DB 관계가 없는 FAQ에는 빈 목록을 반환한다.
    public List<Map<String, Object>> list(String type, long post) {
        if ("faqs".equals(type)) return List.of();
        Specification<Attachment> filter =
                (root, query, cb) ->
                        cb.and(
                                cb.equal(root.get(parent(type)), post),
                                cb.isNull(root.get("deletedAt")));
        return attachments.findAll(filter).stream().map(this::metadata).toList();
    }

    // 공지 또는 자료실 하나에만 파일을 연결한다.
    // 파일명·크기를 검사하고 저장 경로를 기록하며 DB 롤백 시 새 파일을 정리한다.
    @Transactional
    public Map<String, Object> upload(
            Long noticeId,
            Long faqId,
            Long resourceId,
            String name,
            long size,
            Content content,
            long actor)
            throws IOException {
        if (faqId != null
                || java.util.stream.Stream.of(noticeId, resourceId).filter(Objects::nonNull).count()
                        != 1) throw invalid();
        String type = noticeId != null ? "notices" : "resources";
        long post = noticeId != null ? noticeId : resourceId;
        requirePost(type, post, true);
        if (size < 1
                || size > 1_048_576
                || name == null
                || name.isBlank()
                || name.length() > 255
                || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0
                || name.chars().anyMatch(Character::isISOControl)) throw invalid();
        var attachment = Attachment.createForAdmin();
        attachment.setNoticeId(noticeId);
        attachment.setResourceId(resourceId);
        attachment.setUploaderId(actor);
        attachment.setOriginalName(name);
        attachment.setStoredName(UUID.randomUUID().toString());
        java.nio.file.Files.createDirectories(directory);
        var target = directory.resolve(attachment.getStoredName());
        byte[] bytes = content.read();
        if (bytes.length != size) throw invalid();
        java.nio.file.Files.write(target, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
        org.springframework.transaction.support.TransactionSynchronizationManager
                .registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void afterCompletion(int status) {
                                if (status != STATUS_COMMITTED) {
                                    try {
                                        java.nio.file.Files.deleteIfExists(target);
                                    } catch (IOException failure) {
                                        org.slf4j.LoggerFactory.getLogger(AttachmentService.class)
                                                .warn(
                                                        "첨부파일 저장 취소 후 파일 정리에 실패했습니다: {}",
                                                        target,
                                                        failure);
                                    }
                                }
                            }
                        });
        attachment.setStoragePath(target.toString());
        attachment.setMimeType("application/octet-stream");
        attachment.setFileSize(size);
        return metadata(attachments.saveAndFlush(attachment));
    }

    // 게시물 권한과 실제 경로를 확인해 파일을 읽는다.
    // 저장 폴더 밖의 경로·심볼릭 링크 접근을 차단한다.
    public FileDownload download(long id, boolean staff) throws IOException {
        var saved =
                attachments
                        .findById(id)
                        .filter(a -> a.getDeletedAt() == null)
                        .orElseThrow(this::missing);
        String type = saved.getNoticeId() != null ? "notices" : "resources";
        long post = saved.getNoticeId() != null ? saved.getNoticeId() : saved.getResourceId();
        requirePost(type, post, staff);
        var target = java.nio.file.Path.of(saved.getStoragePath()).toAbsolutePath().normalize();
        if (!target.startsWith(directory) || !java.nio.file.Files.isRegularFile(target))
            throw missing();
        if (!target.toRealPath().startsWith(directory.toRealPath())) throw missing();
        return new FileDownload(saved.getOriginalName(), java.nio.file.Files.readAllBytes(target));
    }

    public record FileDownload(String originalName, byte[] content) {}

    // 첨부 메타데이터를 삭제 상태로 표시해 목록·다운로드에서 제외한다.
    @Transactional
    public void delete(long id) {
        var saved =
                attachments
                        .findByIdForUpdate(id)
                        .filter(a -> a.getDeletedAt() == null)
                        .orElseThrow(this::missing);
        saved.setDeletedAt(java.time.Instant.now().truncatedTo(MICROS));
    }

    // 삭제되지 않은 연결 게시물인지 확인하고 공개 다운로드에서는 게시 상태까지 검사한다.
    private void requirePost(String type, long id, boolean staff) {
        boolean allowed =
                switch (type) {
                    case "notices" ->
                            notices.findById(id)
                                    .filter(
                                            n ->
                                                    n.getDeletedAt() == null
                                                            && (staff
                                                                    || "PUBLISHED"
                                                                            .equals(n.getStatus())))
                                    .isPresent();
                    default ->
                            resources
                                    .findById(id)
                                    .filter(
                                            n ->
                                                    n.getDeletedAt() == null
                                                            && (staff
                                                                    || "PUBLISHED"
                                                                            .equals(n.getStatus())))
                                    .isPresent();
                };
        if (!allowed) throw missing();
    }

    private Map<String, Object> metadata(Attachment value) {
        return Map.of(
                "id",
                value.getId(),
                "fileName",
                value.getOriginalName(),
                "contentType",
                value.getMimeType(),
                "sizeBytes",
                value.getFileSize());
    }

    private String parent(String type) {
        return switch (type) {
            case "notices" -> "noticeId";
            case "faqs" -> throw invalid();
            default -> "resourceId";
        };
    }

    private AdminRequestException invalid() {
        return new AdminRequestException(
                HttpStatus.BAD_REQUEST, "INVALID_ATTACHMENT", "첨부 대상과 파일 이름·크기를 확인해 주세요.");
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "ATTACHMENT_NOT_FOUND", "첨부파일 또는 게시물을 찾을 수 없습니다.");
    }

    @FunctionalInterface
    public interface Content {
        byte[] read() throws IOException;
    }
}
