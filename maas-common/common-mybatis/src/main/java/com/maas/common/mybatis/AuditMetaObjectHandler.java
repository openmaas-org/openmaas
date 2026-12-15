/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.mybatis;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.maas.common.core.audit.AuditUser;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * 审计字段自动填充。
 *
 * <p>分层：common-mybatis。插入时填充 {@code createdAt}/{@code updatedAt}，
 * 更新时刷新 {@code updatedAt}；仅当实体存在对应 setter 且值为 null 时填充，不覆盖业务显式赋值。</p>
 * <p>支持 {@link LocalDateTime} 与 {@link OffsetDateTime} 两种时间类型（按 setter 参数类型选择）。</p>
 */
public class AuditMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        fillIfNull(metaObject, "createdAt");
        fillIfNull(metaObject, "updatedAt");
        fillUser(metaObject, "createdBy");
        fillUser(metaObject, "updatedBy");
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        fillIfNull(metaObject, "updatedAt");
        fillUser(metaObject, "updatedBy");
    }

    /** 存在 setter / 当前为 null 时，用审计用户填充 createdBy/updatedBy（按 setter 类型转换）。 */
    private void fillUser(MetaObject metaObject, String field) {
        if (!metaObject.hasSetter(field) || metaObject.getValue(field) != null) {
            return;
        }
        String user = AuditUser.current();
        if (user == null) {
            return;
        }
        Class<?> type = metaObject.getSetterType(field);
        if (type == Long.class) {
            try {
                metaObject.setValue(field, Long.valueOf(user));
            } catch (NumberFormatException ignored) {
                // 非数字用户主体（如用户名）无法写入 Long 字段
            }
        } else if (type == String.class) {
            metaObject.setValue(field, user);
        }
    }

    /**
     * 字段存在 setter 且当前为 null 时按字段类型填充当前时间。
     *
     * @param metaObject 实体元对象
     * @param field      字段名
     */
    private void fillIfNull(MetaObject metaObject, String field) {
        if (!metaObject.hasSetter(field) || metaObject.getValue(field) != null) {
            return;
        }
        Class<?> type = metaObject.getSetterType(field);
        if (type == LocalDateTime.class) {
            metaObject.setValue(field, LocalDateTime.now());
        } else if (type == OffsetDateTime.class) {
            metaObject.setValue(field, OffsetDateTime.now());
        }
    }
}
