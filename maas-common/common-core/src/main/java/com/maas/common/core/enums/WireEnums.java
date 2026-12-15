package com.maas.common.core.enums;

import java.util.function.Supplier;

/**
 * 枚举 wire 解析容错工具（读路径健壮性）。
 *
 * <p>背景：PO→domain 转换时对枚举采用严格解析（{@code fromWire} 遇未知值抛异常），
 * 一旦库中存在历史/外部写入的未知枚举值，会导致整页列表 500。此处提供
 * {@link #safe(Supplier)} 在转换层“降级为 {@code null} + 告警”，保证单行脏数据不拖垮列表。</p>
 *
 * <p>写路径（创建/更新校验）仍应使用严格解析，避免脏值入库。</p>
 */
public final class WireEnums {

    private static final System.Logger LOG = System.getLogger(WireEnums.class.getName());

    private WireEnums() {
    }

    /**
     * 容错执行枚举解析：解析失败返回 {@code null} 并记录告警。
     *
     * @param supplier 枚举解析表达式（如 {@code () -> TaskType.fromWire(po.getTaskType())}）
     * @param <E>      枚举类型
     * @return 解析结果；未知取值或空值返回 {@code null}
     */
    public static <E> E safe(Supplier<E> supplier) {
        if (supplier == null) {
            return null;
        }
        try {
            return supplier.get();
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING,
                    "[WIRE] 未知枚举值已降级为 null（数据兼容）：" + ex.getMessage());
            return null;
        }
    }
}
