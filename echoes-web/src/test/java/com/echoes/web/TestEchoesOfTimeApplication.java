package com.echoes.web;

import org.springframework.boot.SpringApplication;

/** 本地开发入口：直接跑这个 main，会自动拉起一个临时 PostgreSQL 容器，无需手动准备数据库。 */
public class TestEchoesOfTimeApplication {

    public static void main(String[] args) {
        SpringApplication.from(EchoesOfTimeApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
