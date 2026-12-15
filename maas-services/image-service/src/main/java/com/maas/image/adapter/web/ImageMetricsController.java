package com.maas.image.adapter.web;

import com.maas.image.app.service.ImageMetricsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Prometheus 指标导出（内部网络，建议仅监控网段可访问）。 */
@RestController
@RequestMapping("/internal/images")
public class ImageMetricsController {

    private final ImageMetricsService metricsService;

    public ImageMetricsController(ImageMetricsService metricsService) {
        this.metricsService = metricsService;
    }

    /** Prometheus 文本格式。 */
    @GetMapping(value = "/metrics", produces = "text/plain;version=0.0.4;charset=utf-8")
    public String metrics() {
        return metricsService.render();
    }
}
