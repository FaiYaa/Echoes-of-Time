package com.echoes.common.exception;

import com.echoes.common.validation.Username;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ValidationExceptionHandlingTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void 请求体字段校验失败应返回400并逐字段列出原因() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "ab", "nickname": ""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_0400"))
                .andExpect(jsonPath("$.data.username").value("用户名只能包含字母、数字、下划线，长度 4-20"))
                .andExpect(jsonPath("$.data.nickname").value("昵称不能为空"));
    }

    @Test
    void 校验通过时应正常返回() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username": "echoes", "nickname": "小回声"}
                                """))
                .andExpect(status().isOk());
    }

    @lombok.Data
    @lombok.NoArgsConstructor
    static class ProbeForm {

        @Username
        private String username;

        @NotBlank(message = "昵称不能为空")
        private String nickname;
    }

    @RestController
    static class ProbeController {

        @PostMapping("/probe/validate")
        String validate(@Valid @RequestBody ProbeForm form) {
            return form.getNickname();
        }
    }
}
