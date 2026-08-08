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

        assertThat(result.getItems()).containsExactly("a", "b");
        assertThat(result.getTotal()).isEqualTo(7);
        assertThat(result.getPage()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(2);
    }

    @Test
    void 空页应返回空列表而不是null() {
        PageResult<String> result = PageResult.of(
                new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(result.getItems()).isEmpty();
        assertThat(result.getTotal()).isZero();
    }
}
