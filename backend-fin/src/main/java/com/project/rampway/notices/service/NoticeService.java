package com.project.rampway.notices.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.notices.dto.NoticeDtos;
import com.project.rampway.notices.repository.NoticeRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 화면에 게시된 공지를 검색하고 목록 또는 상세로 반환한다.
@Service
public class NoticeService {
    private final NoticeRepository notices;

    // 공개 조건과 정렬은 공지 저장소의 검색 쿼리를 사용한다.
    public NoticeService(NoticeRepository notices) {
        this.notices = notices;
    }

    // 목록과 같이 공개된 공지만 허용하고, 증가한 조회수와 작성자 표시명을 반환한다.
    @Transactional
    public NoticeDtos.NoticeDetail detail(Long id) {
        Instant now = Instant.now();
        if (notices.incrementPublishedViewCount(id, now) == 0) {
            throw notFound();
        }
        var notice = notices.findByIdAndDeletedAtIsNullAndStatusAndPublishedAtLessThanEqual(id, "PUBLISHED", now)
                .orElseThrow(this::notFound);
        return new NoticeDtos.NoticeDetail(notice.getId(), notice.getCategory(), notice.getTitle(),
                Boolean.TRUE.equals(notice.getIsPinned()), notice.getPublishedAt(), notice.getViewCount(),
                notice.getContent(), notice.getAuthorIdReference().getName());
    }

    // 초안, 예약 게시, 삭제된 공지에는 없는 공지와 같은 404를 반환한다.
    private ApiException notFound() {
        return new ApiException(ErrorCode.NOTICE_NOT_FOUND);
    }

    // 제목 또는 본문 검색을 저장소에 전달하고 전체 목록은 10건씩 나눈다.
    @Transactional(readOnly = true)
    public PageResponse<NoticeDtos.NoticeItem> list(Integer page, String category, String keyword, SearchField field) {
        boolean searchTitle = field != SearchField.CONTENT;
        boolean searchBody = field != SearchField.TITLE;
        // 빈 검색어도 문자열로 전달해 PostgreSQL이 lower()의 인자 타입을 올바르게 처리하게 한다.
        String searchKeyword = keyword == null ? "" : keyword.strip();
        return PageResponse.from(notices.searchPublished(blankToNull(category), searchKeyword,
                searchTitle, searchBody, Instant.now(), ListPaging.request(page))
                .map(notice -> new NoticeDtos.NoticeItem(notice.getId(), notice.getCategory(), notice.getTitle(),
                        Boolean.TRUE.equals(notice.getIsPinned()), notice.getPublishedAt(), notice.getViewCount())));
    }

    // 화면에서 빈 문자열을 보내면 해당 필터를 적용하지 않는다.
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // 프런트 검색 드롭다운의 값과 동일한 이름을 사용한다.
    public enum SearchField { TITLE_CONTENT, TITLE, CONTENT }
}
