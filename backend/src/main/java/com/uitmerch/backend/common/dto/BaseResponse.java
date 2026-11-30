package com.uitmerch.backend.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.uitmerch.backend.common.util.TraceIdUtil;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Standard API response envelope for all requests")
public record BaseResponse<T>(
    @JsonProperty("success") boolean success,
    @JsonProperty("message") String message,
    @JsonProperty("data") T data,
    @JsonProperty("meta") PaginationMeta meta,
    @JsonProperty("traceId") String traceId
) {
    public static <T> BaseResponse<T> success(String message, T data) {
        return new BaseResponse<>(true, message, data, null, TraceIdUtil.getTraceId());
    }

    public static <T> BaseResponse<T> success(String message, T data, PaginationMeta meta) {
        return new BaseResponse<>(true, message, data, meta, TraceIdUtil.getTraceId());
    }

    public static <T> BaseResponse<T> error(String message) {
        return new BaseResponse<>(false, message, null, null, TraceIdUtil.getTraceId());
    }

    public static <T> BaseResponse<T> error(String message, T data) {
        return new BaseResponse<>(false, message, data, null, TraceIdUtil.getTraceId());
    }
}
