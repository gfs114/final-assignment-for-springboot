package com.example.backend;

import com.example.backend.exception.BusinessException;
import com.example.backend.exception.GlobalExceptionHandler;
import com.example.backend.exception.ResourceNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerUnitTest {

    private MockMvc mockMvc;
    private GlobalExceptionHandler handler;

    static class DummyPayload {
        @NotBlank(message = "名称不能为空")
        public String name;
    }

    @RestController
    static class DummyController {

        @GetMapping("/test/number")
        int number(@RequestParam @Min(1) int value) {
            return value;
        }

        @PostMapping("/test/validate")
        String validate(@Valid @RequestBody DummyPayload payload) {
            return payload.name;
        }

        @GetMapping("/test/biz400")
        String biz400() {
            throw new BusinessException(400, "业务校验失败");
        }

        @GetMapping("/test/biz401")
        String biz401() {
            throw new BusinessException(401, "用户名或密码错误");
        }

        @GetMapping("/test/notfound")
        String notFound() {
            throw new ResourceNotFoundException("设备", "slug", "missing");
        }

        @GetMapping("/test/dup")
        String duplicate() {
            throw new DuplicateKeyException("duplicate");
        }

        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("unexpected");
        }
    }

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .setControllerAdvice(handler)
                .build();
    }

    @Test
    void dualLayerStatusAndCodeStrictlyMatch() throws Exception {
        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("名称不能为空"))
                .andExpect(jsonPath("$.data.name").value("名称不能为空"));

        mockMvc.perform(get("/test/biz400"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("业务校验失败"));

        mockMvc.perform(get("/test/biz401"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));

        mockMvc.perform(get("/test/notfound"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        mockMvc.perform(get("/test/dup"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500));
    }

    @Test
    void invalidMethodParameterVerbAndContentTypeUseJsonErrors() throws Exception {
        mockMvc.perform(get("/test/number?value=0"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/test/validate"))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value(405));
        mockMvc.perform(post("/test/validate").contentType(MediaType.TEXT_PLAIN).content("invalid"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(415));
    }

    @Test
    void securityExceptionsAreRethrownNeverSwallowed() {
        assertThrows(AccessDeniedException.class,
                () -> handler.handleAccessDeniedException(new AccessDeniedException("denied")));
        assertThrows(AuthorizationDeniedException.class,
                () -> handler.handleAccessDeniedException(new AuthorizationDeniedException("forbidden")));
        assertThrows(BadCredentialsException.class,
                () -> handler.handleAuthenticationException(new BadCredentialsException("bad")));
    }

}
