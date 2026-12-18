package com.project.rampway.resources.service;

import com.project.rampway.attachments.dto.AttachmentItem;
import com.project.rampway.attachments.repository.AttachmentRepository;
import com.project.rampway.common.ContentLocale;
import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.resources.dto.ResourceDtos;
import com.project.rampway.resources.entity.ResourcePost;
import com.project.rampway.resources.repository.ResourcePostRepository;
import java.time.Instant;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 화면에서 볼 수 있는 자료의 목록과 상세를 반환한다.
@Service
public class ResourcePostService {
    private final ResourcePostRepository resources;
    private final AttachmentRepository attachments;

    // 공개 자료 검색과 첨부 여부 확인에 사용하는 저장소를 받는다.
    public ResourcePostService(ResourcePostRepository resources, AttachmentRepository attachments) {
        this.resources = resources;
        this.attachments = attachments;
    }

    // 공개 자료의 조회수를 증가시킨 뒤 본문, 작성자 표시명, 첨부 정보를 읽는다.
    @Transactional
    public ResourceDtos.ResourceDetail detail(Long id, String locale) {
        Instant now = Instant.now();
        if (resources.incrementPublishedViewCount(id, now) == 0) {
            throw notFound();
        }
        var resource = resources.findByIdAndDeletedAtIsNullAndStatusAndPublishedAtLessThanEqual(id, "PUBLISHED", now)
                .orElseThrow(this::notFound);

        // 삭제되지 않은 첨부만 표시 순서대로 반환하며 파일 이름과 용량만 공개한다.
        var files = attachments.findByResourceIdAndDeletedAtIsNullOrderByDisplayOrderAscIdAsc(id).stream()
                .map(file -> new AttachmentItem(file.getId(), file.getOriginalName(), file.getFileSize()))
                .toList();
        return new ResourceDtos.ResourceDetail(resource.getId(), resource.getCategory(), ContentLocale.text(resource.getTranslations(), locale, "title", resource.getTitle()),
                resource.getPublishedAt(), resource.getViewCount(), resource.getDownloadCount(),
                ContentLocale.text(resource.getTranslations(), locale, "content", resource.getContent()), resource.getAuthorIdReference().getName(), files);
    }

    // 비공개·삭제·예약 게시 자료도 존재하지 않는 자료와 같은 응답을 사용한다.
    private ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // 공개 자료를 게시일 최신순으로 10건씩 조회하고, 현재 페이지의 첨부 여부를 한 번에 확인한다.
    @Transactional(readOnly = true)
    public PageResponse<ResourceDtos.ResourceItem> list(Integer page, String category, String keyword, SearchField field, String locale) {
        boolean searchTitle = field != SearchField.CONTENT;
        boolean searchBody = field != SearchField.TITLE;
        var result = resources.searchPublished(locale, blankToNull(category), blankToNull(keyword), searchTitle, searchBody,
                Instant.now(), ListPaging.request(page));
        var ids = result.getContent().stream().map(ResourcePost::getId).toList();
        Set<Long> withAttachments = ids.isEmpty() ? Set.of() : attachments.findResourceIdsWithAttachments(ids);

        return PageResponse.from(result.map(resource -> new ResourceDtos.ResourceItem(
                resource.getId(), resource.getCategory(), ContentLocale.text(resource.getTranslations(), locale, "title", resource.getTitle()), resource.getPublishedAt(),
                resource.getViewCount(), resource.getDownloadCount(), withAttachments.contains(resource.getId()))));
    }

    // 빈 카테고리나 검색어는 필터를 적용하지 않는 값으로 처리한다.
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // 프런트 검색 범위의 이름을 그대로 사용한다.
    public enum SearchField { TITLE_CONTENT, TITLE, CONTENT }
}
