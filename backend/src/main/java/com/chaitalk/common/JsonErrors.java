package com.chaitalk.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import org.slf4j.MDC;

/** Writes the standard ApiError from servlet filters / security handlers, where MVC advice does not reach. */
public final class JsonErrors {
    private JsonErrors() {}

    public static void write(ObjectMapper mapper, HttpServletResponse res, ErrorCode code, String message) throws IOException {
        res.setStatus(code.status().value());
        res.setContentType("application/json");
        mapper.writeValue(res.getWriter(),
                new ApiError(code, message, null, MDC.get(RequestIdFilter.MDC_KEY), Instant.now()));
    }
}
