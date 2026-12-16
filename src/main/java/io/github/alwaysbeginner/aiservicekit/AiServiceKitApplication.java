package io.github.alwaysbeginner.aiservicekit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 四个独立的小场景放在同一个进程里，方便一次跑起来全部看到：
 * 流式输出、限流、标签匹配、索引调优（最后这个只看 sql 目录）。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AiServiceKitApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiServiceKitApplication.class, args);
    }
}
