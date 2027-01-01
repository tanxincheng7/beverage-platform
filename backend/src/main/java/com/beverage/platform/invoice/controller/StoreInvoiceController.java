package com.beverage.platform.invoice.controller;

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

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.annotation.RequireStoreOwner;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.invoice.dto.InvoiceRequestCreateRequest;
import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.dto.InvoiceTitleRequest;
import com.beverage.platform.invoice.dto.InvoiceTitleVo;
import com.beverage.platform.invoice.service.InvoiceRequestService;
import com.beverage.platform.invoice.service.InvoiceTitleService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Invoice 门店发票抬头与开票申请")
@RestController
@RequestMapping("/api/v1/store")
@RequireStoreMember
public class StoreInvoiceController {

    private final InvoiceTitleService titleService;
    private final InvoiceRequestService requestService;
    private final StoreContextProvider storeContextProvider;

    public StoreInvoiceController(InvoiceTitleService titleService, InvoiceRequestService requestService,
                                  StoreContextProvider storeContextProvider) {
        this.titleService = titleService;
        this.requestService = requestService;
        this.storeContextProvider = storeContextProvider;
    }

    @Operation(summary = "本店发票抬头列表（门店成员）")
    @GetMapping("/invoice-titles")
    public ApiResult<List<InvoiceTitleVo>> listTitles() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(titleService.list(ctx.currentStoreId()));
    }

    @Operation(summary = "新增发票抬头（仅 OWNER）")
    @RequireStoreOwner
    @PostMapping("/invoice-titles")
    public ApiResult<InvoiceTitleVo> createTitle(@Valid @RequestBody(required = false) InvoiceTitleRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(titleService.create(ctx.userId(), ctx.currentStoreId(), request));
    }

    @Operation(summary = "修改发票抬头（仅 OWNER；跨店 403）")
    @RequireStoreOwner
    @PutMapping("/invoice-titles/{id}")
    public ApiResult<InvoiceTitleVo> updateTitle(@PathVariable Long id,
                                                 @Valid @RequestBody(required = false) InvoiceTitleRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(titleService.update(ctx.userId(), ctx.currentStoreId(), id, request));
    }

    @Operation(summary = "删除发票抬头（仅 OWNER；逻辑删除）")
    @RequireStoreOwner
    @DeleteMapping("/invoice-titles/{id}")
    public ApiResult<Boolean> deleteTitle(@PathVariable Long id) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(titleService.delete(ctx.currentStoreId(), id));
    }

    @Operation(summary = "提交开票申请（仅 OWNER；后端重算可开票金额）")
    @RequireStoreOwner
    @PostMapping("/invoice-requests")
    public ApiResult<InvoiceRequestVo> submitRequest(
            @Valid @RequestBody(required = false) InvoiceRequestCreateRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(requestService.submit(ctx.userId(), ctx.currentStoreId(), request));
    }

    @Operation(summary = "本店开票申请列表（仅 OWNER）")
    @RequireStoreOwner
    @GetMapping("/invoice-requests")
    public ApiResult<List<InvoiceRequestVo>> listRequests(@RequestParam(required = false) String status) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(requestService.listStore(ctx.currentStoreId(), status));
    }

    @Operation(summary = "本店开票申请详情（仅 OWNER；跨店 403）")
    @RequireStoreOwner
    @GetMapping("/invoice-requests/{id}")
    public ApiResult<InvoiceRequestVo> getRequest(@PathVariable Long id) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(requestService.getStore(ctx.currentStoreId(), id));
    }
}
