package cn.csu.crc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * CodeReview Copilot 业务后端启动入口（端口默认 8081，经 Nginx 转发对外）。
 */
@SpringBootApplication
public class CrcApplication {

    public static void main(String[] args) {
        SpringApplication.run(CrcApplication.class, args);
    }
}
