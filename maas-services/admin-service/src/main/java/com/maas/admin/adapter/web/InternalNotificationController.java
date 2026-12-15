package com.maas.admin.adapter.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.admin.app.service.NotificationService;
import com.maas.common.core.result.Result;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 内部通知写入。 */
@RestController
@RequestMapping("/internal/admin/notifications")
public class InternalNotificationController {

    private final NotificationService service;

    private final ObjectMapper objectMapper;

    public InternalNotificationController(NotificationService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    /** 创建通知。 */
    @PostMapping
    public Result<Void> create(@RequestBody Request request) {
        service.create(request.tenantId(), request.userId(), request.type(), request.title(),
                request.titleKey(), request.content(), request.contentKey(),
                paramsJson(request.params()), request.link());
        return Result.ok(null);
    }

    /** 参数序列化为 JSON；空参数返回 null。 */
    private String paramsJson(Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    /** 通知请求。 */
    public record Request(Long tenantId, String userId, String type, String title,
                          String titleKey, String content, String contentKey,
                          Map<String, Object> params, String link) {
    }
}
