package com.project.rampway.access.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminNotifications;
import com.project.rampway.access.service.AdminNotifications.Item;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/** 현재 관리자 본인의 알림 조회와 읽음 처리를 제공합니다. */
@RestController
@RequestMapping("/api/admin/notifications")
public class AdminNotificationController {
    private final AdminNotifications notifications;

    public AdminNotificationController(AdminNotifications notifications) {
        this.notifications = notifications;
    }

    /** 현재 관리자가 받은 알림을 읽음 상태로 필터링합니다. */
    @GetMapping
    public ResponseEntity<AdminPage<Item>> list(Principal actor, @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(notifications.list(Long.parseLong(actor.getName()), unreadOnly, page, size));
    }

    /** 현재 관리자의 미확인 알림 수를 반환합니다. */
    @GetMapping("/unread-count")
    public ResponseEntity<Unread> unread(Principal actor) {
        return noStore(new Unread(notifications.unread(Long.parseLong(actor.getName()))));
    }

    /** 본인 알림에 대해 최초 읽음 시각을 기록합니다. */
    @PatchMapping("/{id}/read")
    public ResponseEntity<Item> read(Principal actor, @PathVariable @Positive long id) {
        return noStore(notifications.read(Long.parseLong(actor.getName()), id));
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record Unread(long count) {}
}
