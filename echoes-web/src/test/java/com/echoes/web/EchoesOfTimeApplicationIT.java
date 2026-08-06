package com.echoes.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EchoesOfTimeApplicationIT {

    @Test
    void contextLoads() {
        // Spring 容器能连上数据库并正常启动即通过
    }
}
