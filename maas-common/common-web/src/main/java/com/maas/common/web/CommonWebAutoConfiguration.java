/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

/**
 * common-web 自动配置。
 *
 * <p>分层：common-web。向引入本模块的服务注册租户过滤器与全局异常处理器，
 * 由 Spring Boot 自动配置机制加载（见 META-INF 的 AutoConfiguration.imports）。</p>
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CommonWebAutoConfiguration {

    /**
     * 注册租户/链路过滤器；允许业务方定义自己的同名过滤器覆盖。
     *
     * @return 过滤器实例
     */
    @Bean
    @ConditionalOnMissingBean
    public TenantContextFilter tenantContextFilter() {
        return new TenantContextFilter();
    }

    /**
     * 注册全局异常处理器。
     *
     * @return 异常处理器实例
     */
    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    /**
     * 注册浏览器可达 MinIO 预签名基址解析器。
     *
     * @param configuredEndpoint 显式公网地址（可空）
     * @param publicPort MinIO 公网端口
     * @return 解析器
     */
    @Bean
    @ConditionalOnMissingBean
    public MinioPublicEndpointResolver minioPublicEndpointResolver(
            @Value("${maas.minio.public-endpoint:}") String configuredEndpoint,
            @Value("${maas.minio.public-port:${MINIO_PUBLIC_PORT:19000}}") int publicPort) {
        return new MinioPublicEndpointResolver(configuredEndpoint, publicPort);
    }

    /**
     * 雪花 ID 以字符串序列化（boxed {@link Long}）。
     *
     * <p>JavaScript Number 仅 53 位精度，雪花 ID（约 2^61）会在浏览器被四舍五入导致
     * “基模不存在”等问题；此处将 {@code Long} 序列化为字符串规避。primitive {@code long}
     * （如分页 page/size/total）不受影响。</p>
     *
     * @return Jackson 定制器
     */
    @Bean
    @ConditionalOnMissingBean
    public Jackson2ObjectMapperBuilderCustomizer longAsStringJacksonCustomizer() {
        return builder -> builder.serializerByType(Long.class, ToStringSerializer.instance);
    }
}
