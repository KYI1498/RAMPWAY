package com.project.rampway.access.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminNotifications;
import com.project.rampway.access.service.AdminNotifications.Item;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

/** 회원 본인의 환불 완료 및 문의 답변 알림을 제공합니다. */
@RestController
@RequestMapping("/api/notifications")
public class MemberNotificationController {
    private final AdminNotifications notifications;

    public MemberNotificationController(AdminNotifications notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public ResponseEntity<AdminPage<Item>> list(Principal actor,
            @RequestParam(name = "unreadOnly", defaultValue = "false") boolean unreadOnly,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(notifications.listForMember(Long.parseLong(actor.getName()), unreadOnly, page, size));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> unread(Principal actor) {
        return noStore(Map.of("count", notifications.unreadForMember(Long.parseLong(actor.getName()))));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<Item> read(Principal actor, @PathVariable("id") @Positive long id) {
        return noStore(notifications.readForMember(Long.parseLong(actor.getName()), id));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
