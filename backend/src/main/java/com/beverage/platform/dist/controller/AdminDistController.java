package com.beverage.platform.dist.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.dist.dto.CommissionRuleRequest;
import com.beverage.platform.dist.dto.CommissionRuleVo;
import com.beverage.platform.dist.dto.DistConfigVo;
import com.beverage.platform.dist.dto.RelationCreateRequest;
import com.beverage.platform.dist.dto.RelationReparentRequest;
import com.beverage.platform.dist.dto.RelationVo;
import com.beverage.platform.dist.dto.UpdateDistConfigRequest;
import com.beverage.platform.dist.dto.WithdrawPayRequest;
import com.beverage.platform.dist.dto.WithdrawRejectRequest;
import com.beverage.platform.dist.dto.WithdrawVo;
import com.beverage.platform.dist.service.CommissionRuleService;
import com.beverage.platform.dist.service.DistConfigService;
import com.beverage.platform.dist.service.DistQueryService;
import com.beverage.platform.dist.service.DistTreeService;
import com.beverage.platform.dist.service.WithdrawService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Dist 分销组织树/推广奖励规则/提现审核")
@RestController
@RequestMapping("/api/v1/admin/dist")
public class AdminDistController {

    private final DistConfigService configService;
    private final DistTreeService treeService;
    private final CommissionRuleService ruleService;
    private final WithdrawService withdrawService;
    private final DistQueryService queryService;

    public AdminDistController(DistConfigService configService, DistTreeService treeService,
                               CommissionRuleService ruleService, WithdrawService withdrawService,
                               DistQueryService queryService) {
        this.configService = configService;
        this.treeService = treeService;
        this.ruleService = ruleService;
        this.withdrawService = withdrawService;
        this.queryService = queryService;
    }

    @Operation(summary = "读取佣金配置（SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @GetMapping("/config")
    public ApiResult<DistConfigVo> getConfig() {
        return ApiResult.ok(configService.get());
    }

    @Operation(summary = "修改佣金配置（MAX_COMMISSION_LEVEL > 2 拒绝 422 DIST_422_001；SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PutMapping("/config")
    public ApiResult<DistConfigVo> updateConfig(@RequestBody UpdateDistConfigRequest request) {
        return ApiResult.ok(configService.update(request));
    }

    @Operation(summary = "创建组织关系节点（SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/relations")
    public ApiResult<RelationVo> createRelation(@Valid @RequestBody RelationCreateRequest request) {
        return ApiResult.ok(RelationVo.from(treeService.createNode(request.userId(), request.parentId(),
                request.nodeType(), StpUtil.getLoginIdAsLong())));
    }

    @Operation(summary = "组织关系节点列表（SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @GetMapping("/relations")
    public ApiResult<List<RelationVo>> listRelations() {
        return ApiResult.ok(queryService.listRelations());
    }

    @Operation(summary = "迁移组织节点子树（防环 + GET_LOCK 重写路径；SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/relations/{id}/reparent")
    public ApiResult<RelationVo> reparent(@PathVariable Long id,
                                          @RequestBody RelationReparentRequest request) {
        return ApiResult.ok(RelationVo.from(treeService.reparent(id, request == null ? null : request.newParentId(),
                StpUtil.getLoginIdAsLong())));
    }

    @Operation(summary = "新增佣金规则（SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/commission-rules")
    public ApiResult<CommissionRuleVo> createRule(@Valid @RequestBody CommissionRuleRequest request) {
        return ApiResult.ok(ruleService.create(request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "佣金规则列表（SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @GetMapping("/commission-rules")
    public ApiResult<List<CommissionRuleVo>> listRules(@RequestParam(required = false) Integer level,
                                                       @RequestParam(required = false) Long skuId,
                                                       @RequestParam(required = false) String status) {
        return ApiResult.ok(ruleService.list(level, skuId, status));
    }

    @Operation(summary = "修改佣金规则（不影响历史流水快照；SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PutMapping("/commission-rules/{id}")
    public ApiResult<CommissionRuleVo> updateRule(@PathVariable Long id,
                                                  @Valid @RequestBody CommissionRuleRequest request) {
        return ApiResult.ok(ruleService.update(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "删除佣金规则（逻辑删除；SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @DeleteMapping("/commission-rules/{id}")
    public ApiResult<Boolean> deleteRule(@PathVariable Long id) {
        return ApiResult.ok(ruleService.delete(id));
    }

    @Operation(summary = "提现申请列表（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/withdraws")
    public ApiResult<List<WithdrawVo>> listWithdraws(@RequestParam(required = false) String status,
                                                     @RequestParam(required = false) Long userId) {
        return ApiResult.ok(withdrawService.listAdmin(status, userId));
    }

    @Operation(summary = "财务驳回提现申请（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/withdraws/{id}/reject")
    public ApiResult<WithdrawVo> rejectWithdraw(@PathVariable Long id,
                                                @Valid @RequestBody WithdrawRejectRequest request) {
        return ApiResult.ok(withdrawService.reject(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "财务审批并确认线下打款（负余额风控 409 DIST_409_005；SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/withdraws/{id}/pay")
    public ApiResult<WithdrawVo> payWithdraw(@PathVariable Long id,
                                             @Valid @RequestBody WithdrawPayRequest request) {
        return ApiResult.ok(withdrawService.pay(id, request, StpUtil.getLoginIdAsLong()));
    }
}
