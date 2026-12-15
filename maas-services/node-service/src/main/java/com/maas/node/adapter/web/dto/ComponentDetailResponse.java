package com.maas.node.adapter.web.dto;

import com.maas.node.domain.vo.ComponentEvent;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 组件详情响应。
 *
 * @param component 组件视图
 * @param events    事件时间线
 */
@Schema(description = "组件详情")
public record ComponentDetailResponse(NodeComponentResponse component, List<ComponentEvent> events) {
}
