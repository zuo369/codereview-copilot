package cn.csu.crc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 业务后端启动类（模块化单体，端口 8081）。
 *
 * <p>工程由模块 C 于 C3-1 初始化最小骨架（Web + Test），
 * 模块 B 的 B2-1 在此基础上补充 MyBatis / MySQL / Redis 等依赖与 config/common 包。
 */
@SpringBootApplication
public class CrcServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(CrcServerApplication.class, args);
    }
}
