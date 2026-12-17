package com.project.rampway.attachments.admin.controller;

import com.project.rampway.attachments.admin.service.AttachmentService;

import jakarta.validation.constraints.Positive;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;

// 첨부파일 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController("adminAttachmentRestController")
@RequestMapping("/api/admin/attachments")
public class AdminAttachmentRestController {
    private final AttachmentService attachments;

    public AdminAttachmentRestController(AttachmentService attachments) {
        this.attachments = attachments;
    }

    // 공지 또는 자료실 하나에만 파일을 연결한다.
    // 파일명·크기를 검사하고 저장 경로를 기록하며 DB 롤백 시 새 파일을 정리한다.
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> upload(
            @RequestParam(required = false) @Positive Long noticeId,
            @RequestParam(required = false) @Positive Long faqId,
            @RequestParam(required = false) @Positive Long resourceId,
            @RequestParam("file") MultipartFile file,
            Principal actor)
            throws IOException {
        return ResponseEntity.status(201)
                .body(
                        attachments.upload(
                                noticeId,
                                faqId,
                                resourceId,
                                file.getOriginalFilename(),
                                file.getSize(),
                                file::getBytes,
                                Long.parseLong(actor.getName())));
    }

    // 게시물 권한과 실제 경로를 확인해 파일을 읽는다.
    // 저장 폴더 밖의 경로·심볼릭 링크 접근을 차단한다.
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable @Positive long id) throws IOException {
        var file = attachments.download(id, true);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("X-Content-Type-Options", "nosniff")
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.originalName(), StandardCharsets.UTF_8)
                                .build()
                                .toString())
                .body(file.content());
    }

    // 첨부 메타데이터를 삭제 상태로 표시해 목록·다운로드에서 제외한다.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable @Positive long id) {
        attachments.delete(id);
        return ResponseEntity.noContent().build();
    }
}
