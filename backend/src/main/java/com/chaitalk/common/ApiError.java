package com.chaitalk.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

/** The one error format for the whole API. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        ErrorCode code,
        String message,
        Map<String, String> fieldErrors,
        String requestId,
        Instant timestamp) {
}
