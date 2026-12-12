package cn.csu.crc.rule.service;

import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.rule.domain.ReviewRule;
import cn.csu.crc.rule.dto.RuleCreateRequest;
import cn.csu.crc.rule.dto.RuleResponse;
import cn.csu.crc.rule.dto.RuleUpdateRequest;
import cn.csu.crc.rule.mapper.ReviewRuleMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * 规则业务：按用户隔离的 CRUD 与生效策略。
 *
 * <p>唯一性：规则名在同一用户下唯一（表唯一键兜底并发），重名返回 2001；
 * 归属校验：不存在或不属于当前用户一律 2004，不暴露他人资源存在性。</p>
 */
@Service
public class RuleService {

    private final ReviewRuleMapper ruleMapper;

    public RuleService(ReviewRuleMapper ruleMapper) {
        this.ruleMapper = ruleMapper;
    }

    public List<RuleResponse> listRules(Long userId) {
        return ruleMapper.findByUserId(userId).stream().map(RuleResponse::from).toList();
    }

    public RuleResponse createRule(Long userId, RuleCreateRequest request) {
        ReviewRule rule = new ReviewRule();
        rule.setUserId(userId);
        rule.setName(request.name());
        rule.setDescription(request.description());
        rule.setSeverity(request.severity() != null ? request.severity() : Severity.MINOR);
        rule.setEnabled(request.enabled() != null ? request.enabled() : Boolean.TRUE);
        rule.setPromptFragment(request.promptFragment());

        try {
            ruleMapper.insert(rule);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "规则名称已存在");
        }
        return RuleResponse.from(rule);
    }

    /** 选择性更新：仅覆盖请求中非 null 的字段；改名时校验用户内唯一。 */
    public RuleResponse updateRule(Long userId, Long ruleId, RuleUpdateRequest request) {
        ReviewRule existing = requireOwned(userId, ruleId);

        if (request.name() != null && !request.name().equals(existing.getName())) {
            boolean duplicated = ruleMapper.findByUserId(userId).stream()
                    .anyMatch(r -> !r.getId().equals(ruleId) && request.name().equals(r.getName()));
            if (duplicated) {
                throw new BizException(ErrorCode.PARAM_INVALID, "规则名称已存在");
            }
            existing.setName(request.name());
        }
        if (request.description() != null) {
            existing.setDescription(request.description());
        }
        if (request.severity() != null) {
            existing.setSeverity(request.severity());
        }
        if (request.enabled() != null) {
            existing.setEnabled(request.enabled());
        }
        if (request.promptFragment() != null) {
            existing.setPromptFragment(request.promptFragment());
        }

        try {
            if (ruleMapper.update(existing) == 0) {
                throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "规则不存在");
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "规则名称已存在");
        }
        return RuleResponse.from(existing);
    }

    public void deleteRule(Long userId, Long ruleId) {
        if (ruleMapper.deleteById(ruleId, userId) == 0) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "规则不存在");
        }
    }

    /**
     * 生效规则解析：供评审任务（B2-4）注入提示词。
     *
     * <p>{@code ruleIds} 为空表示使用当前用户全部启用规则；否则仅取其中启用的规则，
     * 属于其他用户的 ID 会被忽略。</p>
     */
    public List<ReviewRule> resolveEnabledRules(Long userId, List<Long> ruleIds) {
        boolean filterByIds = ruleIds != null && !ruleIds.isEmpty();
        return ruleMapper.findByUserId(userId).stream()
                .filter(r -> Boolean.TRUE.equals(r.getEnabled()))
                .filter(r -> !filterByIds || ruleIds.stream().anyMatch(id -> Objects.equals(id, r.getId())))
                .toList();
    }

    private ReviewRule requireOwned(Long userId, Long ruleId) {
        ReviewRule rule = ruleMapper.findById(ruleId);
        if (rule == null || !rule.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND, "规则不存在");
        }
        return rule;
    }
}
