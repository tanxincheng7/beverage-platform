package com.beverage.platform.order.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.order.dto.CreateReturnRequest;
import com.beverage.platform.order.dto.ReturnOrderVo;
import com.beverage.platform.order.service.ReturnService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Return 门店售后退货/破损理赔")
@RestController
@RequestMapping("/api/v1/store/returns")
@RequireStoreMember
public class StoreReturnController {

    private final ReturnService returnService;

    public StoreReturnController(ReturnService returnService) {
        this.returnService = returnService;
    }

    @Operation(summary = "提交售后申请（整箱退货 RETURN_GOODS / 破损仅退款 DAMAGE_REFUND；后端重算金额与赠品累计差分）")
    @PostMapping
    public ApiResult<ReturnOrderVo> submit(@Valid @RequestBody CreateReturnRequest request) {
        return ApiResult.ok(returnService.submit(request));
    }

    @Operation(summary = "本店售后单列表")
    @GetMapping
    public ApiResult<List<ReturnOrderVo>> list(@RequestParam(required = false) String status) {
        return ApiResult.ok(returnService.listStore(status));
    }

    @Operation(summary = "本店售后单详情（跨店 403 RETURN_403_001）")
    @GetMapping("/{id}")
    public ApiResult<ReturnOrderVo> detail(@PathVariable Long id) {
        return ApiResult.ok(returnService.storeDetail(id));
    }

    @Operation(summary = "撤回 PENDING 售后申请（释放占用箱数）")
    @PostMapping("/{id}/cancel")
    public ApiResult<ReturnOrderVo> withdraw(@PathVariable Long id) {
        return ApiResult.ok(returnService.withdraw(id));
    }
}
