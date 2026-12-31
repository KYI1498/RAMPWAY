package com.project.rampway.attachments.service;

import com.project.rampway.attachments.entity.Attachment;
import com.project.rampway.attachments.repository.AttachmentRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.resources.repository.ResourcePostRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 파일 경로 검증과 공개 첨부 다운로드 집계를 확인한다.
class AttachmentDownloadServiceTest {
    @TempDir
    Path temp;

    private final AttachmentRepository attachments = mock(AttachmentRepository.class);
    private final ResourcePostRepository resources = mock(ResourcePostRepository.class);

    // 공개 자료의 파일을 원본명으로 제공하고 파일과 게시글 다운로드 수를 함께 올린다.
    @Test
    void servesPublicResourceFileAndIncrementsBothCounters() throws Exception {
        Files.writeString(temp.resolve("stored.pdf"), "PDF");
        var file = new Attachment(1L, null, 15L, "탑승 안내.pdf", "stored.pdf", "stored.pdf",
                "application/pdf", 3L, 0);
        when(attachments.findPublicDownload(eq(20L), any())).thenReturn(Optional.of(file));
        when(attachments.incrementPublicDownloadCount(eq(20L), any())).thenReturn(1);
        when(resources.incrementPublishedDownloadCount(eq(15L), any())).thenReturn(1);

        var download = service(temp).prepare(20L, true);

        assertEquals("탑승 안내.pdf", download.fileName());
        assertEquals(3L, download.size());
        assertEquals(temp.resolve("stored.pdf").toRealPath(), download.file().getFile().toPath());
        verify(attachments).incrementPublicDownloadCount(eq(20L), any());
        verify(resources).incrementPublishedDownloadCount(eq(15L), any());
    }

    // 공유 디렉터리 밖의 실제 파일은 DB에 경로가 있어도 제공하거나 집계하지 않는다.
    @Test
    void deniesPathOutsideStorageRoot() throws Exception {
        Path root = Files.createDirectory(temp.resolve("uploads"));
        Files.writeString(temp.resolve("outside.txt"), "private");
        var file = new Attachment(1L, 15L, null, "외부.txt", "outside.txt", "../outside.txt",
                "text/plain", 7L, 0);
        when(attachments.findPublicDownload(eq(20L), any())).thenReturn(Optional.of(file));

        assertEquals("ATTACHMENT_NOT_FOUND",
                assertThrows(ApiException.class, () -> service(root).prepare(20L, true)).getCode());
        verify(attachments, never()).incrementPublicDownloadCount(anyLong(), any());
        verifyNoInteractions(resources);
    }

    // 공개 공지 첨부의 HEAD 요청은 파일 정보만 확인하고 다운로드 수는 바꾸지 않는다.
    @Test
    void headKeepsCountersUnchanged() throws Exception {
        Files.writeString(temp.resolve("stored.txt"), "file");
        var file = new Attachment(1L, 15L, null, "안내.txt", "stored.txt", "stored.txt",
                "text/plain", 4L, 0);
        when(attachments.findPublicDownload(eq(20L), any())).thenReturn(Optional.of(file));

        assertEquals(4L, service(temp).prepare(20L, false).size());
        verify(attachments, never()).incrementPublicDownloadCount(anyLong(), any());
        verifyNoInteractions(resources);
    }

    private AttachmentDownloadService service(Path root) {
        return new AttachmentDownloadService(attachments, resources, root.toString());
    }
}
