package com.maas.admin.adapter.web;

import com.maas.admin.app.service.NotificationService;
import com.maas.admin.domain.entity.Notification;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.UserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/** 当前用户站内通知。 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /** 通知列表。 */
    @GetMapping
    public Result<List<Response>> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                       @RequestParam(defaultValue = "50") int limit) {
        return Result.ok(service.list(tenant(), user(), unreadOnly, limit).stream()
                .map(this::toResponse).toList());
    }

    /** 未读数。 */
    @GetMapping("/unread-count")
    public Result<Long> unread() {
        return Result.ok(service.unread(tenant(), user()));
    }

    /** 标记单条已读。 */
    @PostMapping("/{id}/read")
    public Result<Void> read(@PathVariable Long id) {
        service.read(tenant(), user(), id);
        return Result.ok(null);
    }

    /** 全部已读。 */
    @PostMapping("/read-all")
    public Result<Void> readAll() {
        service.readAll(tenant(), user());
        return Result.ok(null);
    }

    private long tenant() {
        UserContext context = UserContext.get();
        return context == null || context.getTenantId() == null ? 0L : context.getTenantId();
    }

    private String user() {
        UserContext context = UserContext.get();
        return context == null ? "" : context.getUserId();
    }

    private Response toResponse(Notification notification) {
        return new Response(notification.id(), notification.type(), notification.title(),
                notification.titleKey(), notification.content(), notification.contentKey(),
                notification.paramsJson(), notification.link(), notification.read(),
                notification.createdAt());
    }

    /** 通知响应。 */
    public record Response(Long id, String type, String title, String titleKey, String content,
                           String contentKey, String paramsJson, String link, boolean read,
                           OffsetDateTime createdAt) {
    }
}
