/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.UserService;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 内部用户目录：供应用选择真人聊天对象。 */
@RestController
@RequestMapping("/internal/admin/users")
public class InternalUserDirectoryController {

    private final UserService userService;

    public InternalUserDirectoryController(UserService userService) {
        this.userService = userService;
    }

    /**
     * 同租户用户前缀搜索。
     *
     * @param tenantId 租户 ID
     * @param q        关键词
     * @param limit    条数
     * @return 用户摘要
     */
    @GetMapping("/search")
    public Result<List<UserBrief>> search(@RequestParam long tenantId,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(defaultValue = "20") int limit) {
        PageResult<AdminUser> page = userService.page(tenantId, q, 1, Math.min(Math.max(limit, 1), 50));
        List<UserBrief> rows = page.records().stream()
                .filter(AdminUser::isActive)
                .map(UserBrief::from)
                .toList();
        return Result.ok(rows);
    }

    /**
     * 用户摘要。
     *
     * @param tenantId 租户 ID
     * @param id       用户 ID
     * @return 用户摘要
     */
    @GetMapping("/{id}")
    public Result<UserBrief> get(@RequestParam long tenantId, @PathVariable long id) {
        AdminUser user = userService.detail(id);
        if (user == null || !Long.valueOf(tenantId).equals(user.getTenantId()) || !user.isActive()) {
            return Result.fail(com.maas.common.core.error.ErrorCode.NOT_FOUND, "用户不存在");
        }
        return Result.ok(UserBrief.from(user));
    }

    /** 用户摘要（不暴露邮箱等敏感字段）。 */
    public record UserBrief(Long id, Long tenantId, String username, String displayName) {
        static UserBrief from(AdminUser user) {
            return new UserBrief(user.getId(), user.getTenantId(), user.getUsername(),
                    user.getDisplayName());
        }
    }
}
