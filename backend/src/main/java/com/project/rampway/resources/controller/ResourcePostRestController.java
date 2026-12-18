package com.project.rampway.resources.controller;

import com.project.rampway.common.ContentLocale;
import com.project.rampway.common.dto.PageResponse;
import org.springframework.web.bind.annotation.RequestHeader;
import com.project.rampway.resources.dto.ResourceDtos;
import com.project.rampway.resources.service.ResourcePostService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객이 로그인 없이 자료실 목록과 상세를 조회한다.
@RestController
@RequestMapping("/api/resources")
public class ResourcePostRestController {
    private final ResourcePostService resources;

    // 공개 조건, 조회수 갱신, 목록 조회는 자료실 서비스에 위임한다.
    public ResourcePostRestController(ResourcePostService resources) {
        this.resources = resources;
    }

    // 목록에서 받은 자료 ID로 상세를 조회하고 현재 조회수가 캐시에 남지 않도록 한다.
    @GetMapping("/{id}")
    public ResponseEntity<ResourceDtos.ResourceDetail> detail(@PathVariable("id") Long id,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(resources.detail(id, ContentLocale.resolve(locale, languages)));
    }

    // 페이지는 0부터 시작하고 검색 범위를 생략하면 제목과 본문을 모두 검색한다.
    @GetMapping
    public ResponseEntity<PageResponse<ResourceDtos.ResourceItem>> list(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "searchField", defaultValue = "TITLE_CONTENT") ResourcePostService.SearchField searchField,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(resources.list(page, category, keyword, searchField, ContentLocale.resolve(locale, languages)));
    }
}
