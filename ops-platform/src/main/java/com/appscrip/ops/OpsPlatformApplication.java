package com.appscrip.ops;

import com.appscrip.ops.config.OpsProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(OpsProperties.class)
public class OpsPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpsPlatformApplication.class, args);
    }
}
