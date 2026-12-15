/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.maas.common.web.security.UserContext;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.OffsetDateTime;

/**
 * admin-service 审计字段填充：createdAt/updatedAt + createdBy/updatedBy。
 *
 * <p>分层：bootstrap/config。createdBy/updatedBy 取自 {@link UserContext}（网关注入）；覆盖 common-mybatis 默认填充器。</p>
 */
@Configuration
public class AdminMetaObjectHandler {

    /** 审计填充器（覆盖默认，增加创建/更新人）。 */
    @Bean
    public MetaObjectHandler adminAuditMetaObjectHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject metaObject) {
                fillTime(metaObject, "createdAt");
                fillTime(metaObject, "updatedAt");
                fillUser(metaObject, "createdBy");
                fillUser(metaObject, "updatedBy");
            }

            @Override
            public void updateFill(MetaObject metaObject) {
                fillTime(metaObject, "updatedAt");
                fillUser(metaObject, "updatedBy");
            }

            private void fillTime(MetaObject metaObject, String field) {
                if (metaObject.hasSetter(field) && metaObject.getValue(field) == null
                        && metaObject.getSetterType(field) == OffsetDateTime.class) {
                    metaObject.setValue(field, OffsetDateTime.now());
                }
            }

            private void fillUser(MetaObject metaObject, String field) {
                if (!metaObject.hasSetter(field) || metaObject.getValue(field) != null
                        || metaObject.getSetterType(field) != String.class) {
                    return;
                }
                UserContext context = UserContext.get();
                if (context != null && context.getUserId() != null) {
                    metaObject.setValue(field, context.getUserId());
                }
            }
        };
    }
}
