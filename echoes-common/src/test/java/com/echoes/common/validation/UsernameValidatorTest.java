package com.echoes.common.validation;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UsernameValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    static class Form {

        @Username
        private String username;
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "user_01", "Echoes2026", "abcd", "a_123456789012345678"})
    @NullSource
    void 合法用户名与null应通过(String value) {
        // null 交给 @NotBlank 管，本注解不负责必填校验
        assertThat(validator.validate(new Form(value))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "有中文", "with space", "with-dash", "aaaaaaaaaaaaaaaaaaaaa", ""})
    void 非法用户名应被拒绝(String value) {
        assertThat(validator.validate(new Form(value)))
                .isNotEmpty()
                .allSatisfy(violation ->
                        assertThat(violation.getMessage()).isEqualTo("用户名只能包含字母、数字、下划线，长度 4-20"));
    }
}
