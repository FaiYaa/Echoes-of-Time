package com.echoes.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 应用入口。
 *
 * <p>扫描范围放大到 {@code com.echoes}，让 echoes-common 里的 @Configuration、
 * @RestControllerAdvice 等组件同样被纳入容器。
 */
@SpringBootApplication(scanBasePackages = "com.echoes")
@ConfigurationPropertiesScan("com.echoes")
public class EchoesOfTimeApplication {

    public static void main(String[] args) {
        SpringApplication.run(EchoesOfTimeApplication.class, args);
    }
}
