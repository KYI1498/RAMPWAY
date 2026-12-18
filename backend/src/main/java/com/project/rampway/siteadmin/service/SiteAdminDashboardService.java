package com.project.rampway.siteadmin.service;

import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.siteadmin.domain.SiteBoard;
import com.project.rampway.siteadmin.repository.SiteAdminQueries;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 카드 집계와 목록에 같은 조회 조건을 적용합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SiteAdminDashboardService {
    private final SiteAdminQueries queries;

    public SiteAdminDashboardService(SiteAdminQueries queries) {
        this.queries = queries;
    }

    public Summary summary(LocalDate date) {
        LocalDate effectiveDate = date == null ? LocalDate.now(SiteAdminQueries.KOREA) : date;
        var counts = new Counts(queries.reservations("", null, null, effectiveDate, null, 0, 1).totalElements(),
                queries.cancellations("REQUESTED", 0, 1).totalElements(),
                queries.refunds("REQUESTED", 0, 1).totalElements(),
                queries.inquiries("UNANSWERED", null, "", 0, 1).totalElements());
        return new Summary(MemberRole.ADMIN, effectiveDate, SiteAdminQueries.KOREA.getId(), counts,
                queries.reservations("", null, null, null, null, 0, 5).content(),
                queries.posts(SiteBoard.NOTICES, null, "", 0, 5).content(),
                queries.posts(SiteBoard.FAQS, null, "", 0, 5).content());
    }

    public record Counts(long todayReservations, long pendingCancellationRequests, long pendingRefunds, long unansweredInquiries) {}
    public record Summary(MemberRole role, LocalDate date, String timezone, Counts counts,
                          List<Map<String, Object>> recentReservations, List<Map<String, Object>> recentNotices,
                          List<Map<String, Object>> recentFaqs) {}
}
