package cn.csu.crc.rule.service;

import cn.csu.crc.common.enums.Severity;
import cn.csu.crc.common.error.ErrorCode;
import cn.csu.crc.common.exception.BizException;
import cn.csu.crc.rule.domain.ReviewRule;
import cn.csu.crc.rule.dto.RuleCreateRequest;
import cn.csu.crc.rule.dto.RuleResponse;
import cn.csu.crc.rule.dto.RuleUpdateRequest;
import cn.csu.crc.rule.mapper.ReviewRuleMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RuleService 单元测试：默认值、重名 2001、归属 2004、选择性更新与生效规则解析。
 */
@ExtendWith(MockitoExtension.class)
class RuleServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private ReviewRuleMapper ruleMapper;

    @InjectMocks
    private RuleService ruleService;

    @Test
    void listRulesShouldMapAllFields() {
        when(ruleMapper.findByUserId(USER_ID)).thenReturn(List.of(rule(1L, "空指针", Severity.BLOCKER, true)));

        List<RuleResponse> result = ruleService.listRules(USER_ID);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).name()).isEqualTo("空指针");
        assertThat(result.get(0).severity()).isEqualTo(Severity.BLOCKER);
        assertThat(result.get(0).enabled()).isTrue();
    }

    @Test
    void createShouldApplyDefaultsWhenSeverityAndEnabledAbsent() {
        RuleCreateRequest request = new RuleCreateRequest("命名规范", null, null, null, "检查命名");

        RuleResponse response = ruleService.createRule(USER_ID, request);

        ArgumentCaptor<ReviewRule> captor = ArgumentCaptor.forClass(ReviewRule.class);
        verify(ruleMapper).insert(captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(Severity.MINOR);
        assertThat(captor.getValue().getEnabled()).isTrue();
        assertThat(captor.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(response.name()).isEqualTo("命名规范");
    }

    @Test
    void createShouldKeepExplicitSeverityAndEnabled() {
        RuleCreateRequest request = new RuleCreateRequest("日志规范", "说明", Severity.MAJOR, false, "检查日志");

        ruleService.createRule(USER_ID, request);

        ArgumentCaptor<ReviewRule> captor = ArgumentCaptor.forClass(ReviewRule.class);
        verify(ruleMapper).insert(captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(Severity.MAJOR);
        assertThat(captor.getValue().getEnabled()).isFalse();
    }

    @Test
    void createDuplicateNameShouldReturn2001() {
        when(ruleMapper.insert(any())).thenThrow(new DuplicateKeyException("uk_user_rule_name"));

        assertThatThrownBy(() -> ruleService.createRule(USER_ID,
                new RuleCreateRequest("命名规范", null, null, null, "检查命名")))
                .isInstanceOf(BizException.class)
                .hasMessage("规则名称已存在")
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
    }

    @Test
    void updateShouldReturn2004WhenRuleMissing() {
        when(ruleMapper.findById(99L)).thenReturn(null);

        assertThatThrownBy(() -> ruleService.updateRule(USER_ID, 99L, new RuleUpdateRequest(null, null, null, false, null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(ruleMapper, never()).update(any());
    }

    @Test
    void updateShouldReturn2004WhenRuleBelongsToAnotherUser() {
        ReviewRule foreign = rule(5L, "他人规则", Severity.MAJOR, true);
        foreign.setUserId(2L);
        when(ruleMapper.findById(5L)).thenReturn(foreign);

        assertThatThrownBy(() -> ruleService.updateRule(USER_ID, 5L, new RuleUpdateRequest(null, null, null, false, null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(ruleMapper, never()).update(any());
    }

    @Test
    void updateShouldPatchOnlyProvidedFields() {
        ReviewRule existing = rule(1L, "空指针", Severity.BLOCKER, true);
        when(ruleMapper.findById(1L)).thenReturn(existing);
        when(ruleMapper.update(any())).thenReturn(1);

        RuleResponse response = ruleService.updateRule(USER_ID, 1L,
                new RuleUpdateRequest(null, null, null, false, null));

        assertThat(existing.getName()).isEqualTo("空指针");
        assertThat(existing.getSeverity()).isEqualTo(Severity.BLOCKER);
        assertThat(response.enabled()).isFalse();
    }

    @Test
    void updateRenameToExistingNameShouldReturn2001() {
        ReviewRule existing = rule(1L, "空指针", Severity.BLOCKER, true);
        ReviewRule other = rule(2L, "资源释放", Severity.MAJOR, true);
        when(ruleMapper.findById(1L)).thenReturn(existing);
        when(ruleMapper.findByUserId(USER_ID)).thenReturn(List.of(existing, other));

        assertThatThrownBy(() -> ruleService.updateRule(USER_ID, 1L,
                new RuleUpdateRequest("资源释放", null, null, null, null)))
                .isInstanceOf(BizException.class)
                .hasMessage("规则名称已存在");
        verify(ruleMapper, never()).update(any());
    }

    @Test
    void updateSameNameShouldNotTriggerConflictCheck() {
        ReviewRule existing = rule(1L, "空指针", Severity.BLOCKER, true);
        when(ruleMapper.findById(1L)).thenReturn(existing);
        when(ruleMapper.update(any())).thenReturn(1);

        RuleResponse response = ruleService.updateRule(USER_ID, 1L,
                new RuleUpdateRequest("空指针", "新说明", null, null, null));

        assertThat(response.description()).isEqualTo("新说明");
    }

    @Test
    void updateAffectedZeroRowsShouldReturn2004() {
        when(ruleMapper.findById(1L)).thenReturn(rule(1L, "空指针", Severity.BLOCKER, true));
        when(ruleMapper.update(any())).thenReturn(0);

        assertThatThrownBy(() -> ruleService.updateRule(USER_ID, 1L,
                new RuleUpdateRequest(null, null, null, false, null)))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void deleteShouldReturn2004WhenNothingDeleted() {
        when(ruleMapper.deleteById(9L, USER_ID)).thenReturn(0);

        assertThatThrownBy(() -> ruleService.deleteRule(USER_ID, 9L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void deleteShouldPassUserIdScope() {
        when(ruleMapper.deleteById(3L, USER_ID)).thenReturn(1);

        ruleService.deleteRule(USER_ID, 3L);

        verify(ruleMapper).deleteById(3L, USER_ID);
    }

    @Test
    void resolveEnabledRulesShouldReturnAllEnabledWhenRuleIdsEmpty() {
        when(ruleMapper.findByUserId(USER_ID)).thenReturn(List.of(
                rule(1L, "启用A", Severity.BLOCKER, true),
                rule(2L, "禁用B", Severity.MAJOR, false),
                rule(3L, "启用C", Severity.INFO, true)));

        List<ReviewRule> result = ruleService.resolveEnabledRules(USER_ID, null);

        assertThat(result).extracting(ReviewRule::getName).containsExactly("启用A", "启用C");
    }

    @Test
    void resolveEnabledRulesShouldIntersectWithGivenIds() {
        when(ruleMapper.findByUserId(USER_ID)).thenReturn(List.of(
                rule(1L, "启用A", Severity.BLOCKER, true),
                rule(2L, "启用B", Severity.MAJOR, true),
                rule(3L, "禁用C", Severity.INFO, false)));

        List<ReviewRule> result = ruleService.resolveEnabledRules(USER_ID, List.of(2L, 3L, 99L));

        assertThat(result).extracting(ReviewRule::getId).containsExactly(2L);
    }

    private ReviewRule rule(Long id, String name, Severity severity, boolean enabled) {
        ReviewRule rule = new ReviewRule();
        rule.setId(id);
        rule.setUserId(USER_ID);
        rule.setName(name);
        rule.setDescription(name + "说明");
        rule.setSeverity(severity);
        rule.setEnabled(enabled);
        rule.setPromptFragment(name + "片段");
        return rule;
    }
}
