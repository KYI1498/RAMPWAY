package com.project.rampway.attachments.restController;

import com.project.rampway.attachments.service.AttachmentDownloadService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 공개 게시글의 파일을 로그인 없이 다운로드한다.
@RestController
@RequestMapping("/api/attachments")
public class AttachmentRestController {
    private final AttachmentDownloadService downloads;

    // 공개 권한 확인, 파일 준비, 횟수 집계는 다운로드 서비스에 위임한다.
    public AttachmentRestController(AttachmentDownloadService downloads) {
        this.downloads = downloads;
    }

    // 한글 원본명도 브라우저에서 사용할 수 있게 UTF-8 다운로드 헤더를 설정한다.
    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable("id") Long id, HttpServletRequest request) {
        var download = downloads.prepare(id, "GET".equals(request.getMethod()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(download.fileName(), StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(download.size())
                .body(download.file());
    }
}
