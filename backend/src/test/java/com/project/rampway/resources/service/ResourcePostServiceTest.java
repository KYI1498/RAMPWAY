package com.project.rampway.resources.service;

import com.project.rampway.attachments.dto.AttachmentItem;
import com.project.rampway.attachments.entity.Attachment;
import com.project.rampway.attachments.repository.AttachmentRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.entity.Member;
import com.project.rampway.resources.entity.ResourcePost;
import com.project.rampway.resources.repository.ResourcePostRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 자료 검색 조건과 첨부 여부가 목록 응답에 반영되는지 확인한다.
class ResourcePostServiceTest {
    private final ResourcePostRepository resources = mock(ResourcePostRepository.class);
    private final AttachmentRepository attachments = mock(AttachmentRepository.class);
    private final ResourcePostService service = new ResourcePostService(resources, attachments);

    // 공개 상세에는 증가한 조회수와 작성자, 공개용 첨부 메타데이터를 반환한다.
    @Test
    void mapsPublishedDetailAndAttachmentMetadata() {
        var resource = mock(ResourcePost.class);
        var author = mock(Member.class);
        var file = mock(Attachment.class);
        when(resources.incrementPublishedViewCount(eq(20L), any())).thenReturn(1);
        when(resources.findByIdAndDeletedAtIsNullAndStatusAndPublishedAtLessThanEqual(eq(20L), eq("PUBLISHED"), any()))
                .thenReturn(Optional.of(resource));
        when(resource.getContent()).thenReturn("승선 안내 본문");
        when(resource.getViewCount()).thenReturn(4);
        when(resource.getDownloadCount()).thenReturn(2);
        when(resource.getAuthorIdReference()).thenReturn(author);
        when(author.getName()).thenReturn("운영팀");
        when(attachments.findByResourceIdAndDeletedAtIsNullOrderByDisplayOrderAscIdAsc(20L)).thenReturn(List.of(file));
        when(file.getId()).thenReturn(30L);
        when(file.getOriginalName()).thenReturn("안내.pdf");
        when(file.getFileSize()).thenReturn(1200L);

        var detail = service.detail(20L, "ko");

        assertEquals("승선 안내 본문", detail.content());
        assertEquals("운영팀", detail.authorName());
        assertEquals(4, detail.viewCount());
        assertEquals(2, detail.downloadCount());
        assertEquals(List.of(new AttachmentItem(30L, "안내.pdf", 1200L)), detail.attachments());
    }

    // 공개 조건을 통과하지 못한 자료의 첨부 목록은 조회하지 않는다.
    @Test
    void hidesAttachmentsWhenResourceIsNotPublic() {
        var error = assertThrows(ApiException.class, () -> service.detail(20L, "ko"));

        assertEquals(404, error.getStatus().value());
        assertEquals("RESOURCE_NOT_FOUND", error.getCode());
        verifyNoInteractions(attachments);
    }

    // 카테고리와 본문 검색을 적용하고 현재 페이지의 자료들만 첨부 여부를 확인한다.
    @Test
    void mapsOnePageAndChecksAttachmentsInBatch() {
        var page = PageRequest.of(1, 10);
        var first = mock(ResourcePost.class);
        var second = mock(ResourcePost.class);
        when(first.getId()).thenReturn(20L);
        when(second.getId()).thenReturn(19L);
        when(first.getViewCount()).thenReturn(2);
        when(first.getDownloadCount()).thenReturn(3);
        when(second.getViewCount()).thenReturn(0);
        when(second.getDownloadCount()).thenReturn(0);
        when(resources.searchPublished(eq("ko"), eq("GENERAL"), eq("터미널"), eq(false), eq(true), any(), eq(page)))
                .thenReturn(new PageImpl<>(List.of(first, second), page, 12));
        when(attachments.findResourceIdsWithAttachments(List.of(20L, 19L))).thenReturn(Set.of(20L));

        var result = service.list(1, " GENERAL ", " 터미널 ", ResourcePostService.SearchField.CONTENT, "ko");

        assertEquals(10, result.size());
        assertEquals(12L, result.totalElements());
        assertTrue(result.content().get(0).hasAttachments());
        assertEquals(3, result.content().get(0).downloadCount());
        assertFalse(result.content().get(1).hasAttachments());
        verify(attachments).findResourceIdsWithAttachments(List.of(20L, 19L));
    }

    // 검색 결과가 비어 있으면 빈 ID 조건으로 첨부 저장소를 호출하지 않는다.
    @Test
    void skipsAttachmentLookupForEmptyPage() {
        var page = PageRequest.of(0, 10);
        when(resources.searchPublished(eq("ko"), isNull(), isNull(), eq(true), eq(true), any(), eq(page)))
                .thenReturn(Page.empty(page));

        var result = service.list(null, "", " ", ResourcePostService.SearchField.TITLE_CONTENT, "ko");

        assertEquals(0, result.page());
        assertTrue(result.content().isEmpty());
        verifyNoInteractions(attachments);
    }
}
