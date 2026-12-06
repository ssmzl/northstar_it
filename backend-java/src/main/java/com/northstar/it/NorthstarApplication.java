package com.northstar.it;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Northstar IT 后端启动类。
 */
@SpringBootApplication
@EnableScheduling
public class NorthstarApplication {

    public static void main(String[] args) {
        SpringApplication.run(NorthstarApplication.class, args);
    }
}
