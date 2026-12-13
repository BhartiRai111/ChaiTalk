package com.chaitalk;

import com.chaitalk.config.AppProps;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProps.class)
@org.springframework.scheduling.annotation.EnableScheduling
public class ChaiTalkApplication {
    public static void main(String[] args) {
        SpringApplication.run(ChaiTalkApplication.class, args);
    }
}
