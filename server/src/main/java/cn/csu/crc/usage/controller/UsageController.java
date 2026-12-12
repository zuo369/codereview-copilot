package cn.csu.crc.usage.controller;

import cn.csu.crc.auth.security.UserContext;
import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.usage.dto.UsageSummaryResponse;
import cn.csu.crc.usage.service.UsageService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 用量与费用统计接口，契约见架构说明书 5.2 节「规则与用量」。
 */
@RestController
@RequestMapping("/api/v1/usage")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    /**
     * 用量与费用聚合。
     *
     * <p>{@code from}/{@code to} 为 ISO 日期（yyyy-MM-dd），均省略时取最近 30 天；
     * 只传 {@code from} 时 to 取今天；只传 {@code to} 时 from=to-29。</p>
     */
    @GetMapping("/summary")
    public ApiResponse<UsageSummaryResponse> summary(
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(usageService.summary(UserContext.require().userId(), from, to));
    }
}
