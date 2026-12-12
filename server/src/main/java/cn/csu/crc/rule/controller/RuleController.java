package cn.csu.crc.rule.controller;

import cn.csu.crc.common.api.ApiResponse;
import cn.csu.crc.rule.dto.RuleCreateRequest;
import cn.csu.crc.rule.dto.RuleResponse;
import cn.csu.crc.rule.dto.RuleUpdateRequest;
import cn.csu.crc.rule.service.RuleService;
import cn.csu.crc.auth.security.UserContext;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 自定义规则接口，契约见架构说明书 5.2 节「规则与用量」。
 *
 * <p>全部接口按当前登录用户隔离（JWT 或设备令牌均可），越权访问返回 2004。</p>
 */
@RestController
@RequestMapping("/api/v1/rules")
public class RuleController {

    private final RuleService ruleService;

    public RuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    /** 当前用户的规则列表。 */
    @GetMapping
    public ApiResponse<List<RuleResponse>> list() {
        return ApiResponse.ok(ruleService.listRules(UserContext.require().userId()));
    }

    /** 新建规则。 */
    @PostMapping
    public ApiResponse<RuleResponse> create(@Valid @RequestBody RuleCreateRequest request) {
        return ApiResponse.ok(ruleService.createRule(UserContext.require().userId(), request));
    }

    /** 更新规则（选择性更新，null 字段保持不变）。 */
    @PutMapping("/{id}")
    public ApiResponse<RuleResponse> update(@PathVariable("id") Long id,
                                            @Valid @RequestBody RuleUpdateRequest request) {
        return ApiResponse.ok(ruleService.updateRule(UserContext.require().userId(), id, request));
    }

    /** 删除规则。 */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable("id") Long id) {
        ruleService.deleteRule(UserContext.require().userId(), id);
        return ApiResponse.ok();
    }
}
