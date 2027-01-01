package com.beverage.platform.dist.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.dist.dto.CommissionAccountVo;
import com.beverage.platform.dist.dto.CommissionLedgerVo;
import com.beverage.platform.dist.dto.TeamVo;
import com.beverage.platform.dist.dto.WithdrawCreateRequest;
import com.beverage.platform.dist.dto.WithdrawVo;
import com.beverage.platform.dist.service.DistQueryService;
import com.beverage.platform.dist.service.WithdrawService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Dist Me 个人推广团队/推广奖励与业务提成/提现")
@RestController
@RequestMapping("/api/v1/dist/me")
public class DistMeController {

    private final DistQueryService queryService;
    private final WithdrawService withdrawService;

    public DistMeController(DistQueryService queryService, WithdrawService withdrawService) {
        this.queryService = queryService;
        this.withdrawService = withdrawService;
    }

    @Operation(summary = "本人推广团队（直接/间推；仅 PROMOTER / SALESMAN）")
    @SaCheckRole(value = {"PROMOTER", "SALESMAN"}, mode = SaMode.OR)
    @GetMapping("/team")
    public ApiResult<TeamVo> myTeam() {
        return ApiResult.ok(queryService.myTeam(StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "本人佣金账户余额（含负数欠款提示；仅 PROMOTER / SALESMAN）")
    @SaCheckRole(value = {"PROMOTER", "SALESMAN"}, mode = SaMode.OR)
    @GetMapping("/commission-account")
    public ApiResult<CommissionAccountVo> myAccount() {
        return ApiResult.ok(queryService.myAccount(StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "本人推广奖励/业务提成流水（仅 PROMOTER / SALESMAN）")
    @SaCheckRole(value = {"PROMOTER", "SALESMAN"}, mode = SaMode.OR)
    @GetMapping("/commission-ledger")
    public ApiResult<List<CommissionLedgerVo>> myLedger(@RequestParam(required = false) String status,
                                                        @RequestParam(required = false) String entryType) {
        return ApiResult.ok(queryService.myLedger(StpUtil.getLoginIdAsLong(), status, entryType));
    }

    @Operation(summary = "本人提现记录（仅 PROMOTER / SALESMAN）")
    @SaCheckRole(value = {"PROMOTER", "SALESMAN"}, mode = SaMode.OR)
    @GetMapping("/withdraws")
    public ApiResult<List<WithdrawVo>> myWithdraws() {
        return ApiResult.ok(queryService.myWithdraws(StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "提交提现申请（requestNo 幂等；仅 PROMOTER / SALESMAN）")
    @SaCheckRole(value = {"PROMOTER", "SALESMAN"}, mode = SaMode.OR)
    @PostMapping("/withdraws")
    public ApiResult<WithdrawVo> submitWithdraw(@Valid @RequestBody WithdrawCreateRequest request) {
        return ApiResult.ok(withdrawService.submit(StpUtil.getLoginIdAsLong(), request));
    }
}
