package com.echoes.common.result;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResultTest {

    @Test
    void 应从SpringData的Page正确转换() {
        PageResult<String> result = PageResult.of(
                new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 7));

        assertThat(result.items()).containsExactly("a", "b");
        assertThat(result.total()).isEqualTo(7);
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(2);
    }

    @Test
    void 空页应返回空列表而不是null() {
        PageResult<String> result = PageResult.of(
                new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(result.items()).isEmpty();
        assertThat(result.total()).isZero();
    }
}
