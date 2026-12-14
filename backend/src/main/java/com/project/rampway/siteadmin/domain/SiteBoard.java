package com.project.rampway.siteadmin.domain;

import java.util.Locale;

/** 기존 게시판별 스키마를 공개 API 경로에 연결합니다. SQL 식별자는 이 enum의 고정값만 사용합니다. */
public enum SiteBoard {
    NOTICES("notices", "title", "content", "status", "notice_id"),
    FAQS("faqs", "question", "answer", "coalesce(site_status, case when is_active then 'PUBLISHED' else 'HIDDEN' end)", "faq_id"),
    RESOURCES("resources", "title", "content", "status", "resource_id");

    public final String table;
    public final String title;
    public final String content;
    public final String status;
    public final String attachmentParent;

    SiteBoard(String table, String title, String content, String status, String attachmentParent) {
        this.table = table;
        this.title = title;
        this.content = content;
        this.status = status;
        this.attachmentParent = attachmentParent;
    }

    public static SiteBoard from(String path) {
        return valueOf(path.toUpperCase(Locale.ROOT));
    }

    public String fields() {
        return "id, " + title + ", category, " + status
                + " as status, author_id as \"authorId\", created_at as \"createdAt\", updated_at as \"updatedAt\"";
    }
}
