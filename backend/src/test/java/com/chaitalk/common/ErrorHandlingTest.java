package com.chaitalk.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chaitalk.health.PingController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest({PingController.class, ErrorHandlingTest.Boom.class})
@Import({GlobalExceptionHandler.class, RequestIdFilter.class, ErrorHandlingTest.Boom.class, ErrorHandlingTest.OpenSecurity.class})
class ErrorHandlingTest {

    @org.springframework.boot.test.context.TestConfiguration
    static class OpenSecurity {
        @org.springframework.context.annotation.Bean
        org.springframework.security.web.SecurityFilterChain open(org.springframework.security.config.annotation.web.builders.HttpSecurity http) throws Exception {
            return http.csrf(c -> c.disable()).authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        }
    }

    @RestController
    static class Boom {
        @GetMapping("/test/app")
        void app() {
            throw new AppException(ErrorCode.CONFLICT, "Email already registered");
        }

        @GetMapping("/test/crash")
        void crash() {
            throw new IllegalStateException("secret internals");
        }
    }

    // WebMvcTest also scans servlet Filter beans; JwtAuthFilter needs this.
    @org.springframework.test.context.bean.override.mockito.MockitoBean com.chaitalk.auth.JwtService jwtService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean com.chaitalk.config.RateLimiter rateLimiter;

    @Autowired MockMvc mvc;

    @Test
    void pingWorksAndSetsRequestId() throws Exception {
        mvc.perform(get("/api/ping"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void appExceptionUsesStandardFormat() throws Exception {
        mvc.perform(get("/test/app"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value("Email already registered"))
                .andExpect(jsonPath("$.requestId").exists());
    }

    @Test
    void unexpectedErrorHidesInternals() throws Exception {
        mvc.perform(get("/test/crash"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Something went wrong"));
    }

    @Test
    void unknownPathIsStandardNotFound() throws Exception {
        mvc.perform(get("/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
