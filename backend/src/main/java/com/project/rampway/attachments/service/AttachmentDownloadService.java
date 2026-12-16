package com.project.rampway.attachments.service;

import com.project.rampway.attachments.repository.AttachmentRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.resources.repository.ResourcePostRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 공개 게시글 첨부의 접근을 확인하고 다운로드 가능한 파일과 응답 메타데이터를 준비한다.
@Service
public class AttachmentDownloadService {
    private final AttachmentRepository attachments;
    private final ResourcePostRepository resources;
    private final Path storageRoot;

    // 실제 파일은 관리자 백엔드와 공유하는 설정 디렉터리에서 읽는다.
    public AttachmentDownloadService(AttachmentRepository attachments, ResourcePostRepository resources,
                                     @Value("${rampway.attachments.storage-root:uploads}") String storageRoot) {
        this.attachments = attachments;
        this.resources = resources;
        this.storageRoot = Path.of(storageRoot).toAbsolutePath().normalize();
    }

    @Transactional
    public Download prepare(Long id, boolean countDownload) {
        Instant now = Instant.now();
        var attachment = attachments.findPublicDownload(id, now).orElseThrow(this::notFound);
        Path file = resolveFile(attachment.getStoragePath());
        long size;
        try {
            size = Files.size(file);
        } catch (IOException exception) {
            throw notFound();
        }

        // HEAD는 파일을 전송하지 않으므로 횟수를 올리지 않는다.
        if (countDownload) {
            incrementCounts(id, now, attachment.getResourceId());
        }
        return new Download(new FileSystemResource(file), safeFileName(attachment.getOriginalName()), size);
    }

    // 게시 상태가 바뀌면 트랜잭션을 롤백해 파일별 집계도 남기지 않는다.
    private void incrementCounts(Long id, Instant now, Long resourceId) {
        if ((resourceId != null && resources.incrementPublishedDownloadCount(resourceId, now) == 0)
                || attachments.incrementPublicDownloadCount(id, now) == 0) {
            throw notFound();
        }
    }

    // 상대 경로는 공유 디렉터리 기준이며, 실제 경로까지 확인해 심볼릭 링크로 디렉터리를 벗어나지 못하게 한다.
    private Path resolveFile(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            throw notFound();
        }
        try {
            Path root = storageRoot.toRealPath();
            Path candidate = storageRoot.resolve(storedPath).normalize();
            if (!candidate.startsWith(storageRoot) && !candidate.startsWith(root)) {
                throw notFound();
            }
            Path file = candidate.toRealPath();
            if (!file.startsWith(root) || !Files.isRegularFile(file) || !Files.isReadable(file)) {
                throw notFound();
            }
            return file;
        } catch (IOException | InvalidPathException exception) {
            throw notFound();
        }
    }

    // 다운로드 이름에서 경로와 제어문자만 제거하고 한글 등 원본 이름은 유지한다.
    private String safeFileName(String originalName) {
        String name = originalName == null ? "" : originalName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
        return name.isBlank() || ".".equals(name) || "..".equals(name) ? "attachment" : name;
    }

    private ApiException notFound() {
        return new ApiException(ErrorCode.ATTACHMENT_NOT_FOUND);
    }

    // 실제 파일과 다운로드 응답에 사용할 이름, 바이트 크기를 전달한다.
    public record Download(FileSystemResource file, String fileName, long size) {}
}
