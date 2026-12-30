package com.beverage.platform.warehouse.controller;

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
import com.beverage.platform.warehouse.dto.BatchDeleteVo;
import com.beverage.platform.warehouse.dto.CoverageCreateRequest;
import com.beverage.platform.warehouse.dto.CoverageVo;
import com.beverage.platform.warehouse.dto.FreightTemplateSaveRequest;
import com.beverage.platform.warehouse.dto.FreightTemplateVo;
import com.beverage.platform.warehouse.dto.IdsRequest;
import com.beverage.platform.warehouse.dto.PageResultVo;
import com.beverage.platform.warehouse.dto.StockAdjustRequest;
import com.beverage.platform.warehouse.dto.StockLogVo;
import com.beverage.platform.warehouse.dto.StockPurchaseInRequest;
import com.beverage.platform.warehouse.dto.StockTransferVo;
import com.beverage.platform.warehouse.dto.TransferCreateRequest;
import com.beverage.platform.warehouse.dto.WarehouseSaveRequest;
import com.beverage.platform.warehouse.dto.WarehouseStockVo;
import com.beverage.platform.warehouse.dto.WarehouseVo;
import com.beverage.platform.warehouse.facade.StockSnapshot;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;
import com.beverage.platform.warehouse.service.FreightTemplateService;
import com.beverage.platform.warehouse.service.StockQueryService;
import com.beverage.platform.warehouse.service.StockTransferService;
import com.beverage.platform.warehouse.service.WarehouseAdminService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 后台仓储管理接口。权限：主数据/覆盖/运费模板写操作仅 SUPER_ADMIN/ADMIN；库存与调拨操作 SUPER_ADMIN/ADMIN/WAREHOUSE。
 */
@Tag(name = "Admin Warehouse 仓储管理")
@RestController
@RequestMapping("/api/v1/admin/warehouses")
public class AdminWarehouseController {

    private final WarehouseAdminService warehouseAdminService;
    private final FreightTemplateService freightTemplateService;
    private final StockQueryService stockQueryService;
    private final StockTransferService stockTransferService;
    private final WarehouseStockFacade warehouseStockFacade;

    public AdminWarehouseController(WarehouseAdminService warehouseAdminService,
                                    FreightTemplateService freightTemplateService,
                                    StockQueryService stockQueryService,
                                    StockTransferService stockTransferService,
                                    WarehouseStockFacade warehouseStockFacade) {
        this.warehouseAdminService = warehouseAdminService;
        this.freightTemplateService = freightTemplateService;
        this.stockQueryService = stockQueryService;
        this.stockTransferService = stockTransferService;
        this.warehouseStockFacade = warehouseStockFacade;
    }

    // ============ 仓库档案 ============

    @Operation(summary = "仓库列表")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping
    public ApiResult<List<WarehouseVo>> listWarehouses(@RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String keyword) {
        return ApiResult.ok(warehouseAdminService.listWarehouses(status, keyword));
    }

    @Operation(summary = "新增仓库")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping
    public ApiResult<WarehouseVo> createWarehouse(@Valid @RequestBody WarehouseSaveRequest request) {
        return ApiResult.ok(warehouseAdminService.createWarehouse(request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "更新仓库（含启停/默认仓）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PutMapping("/{id}")
    public ApiResult<WarehouseVo> updateWarehouse(@PathVariable Long id,
                                                  @Valid @RequestBody WarehouseSaveRequest request) {
        return ApiResult.ok(warehouseAdminService.updateWarehouse(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "批量删除仓库（存在覆盖或库存时拒绝）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteWarehouses(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(warehouseAdminService.batchDeleteWarehouses(request.ids())));
    }

    // ============ 覆盖区域 ============

    @Operation(summary = "仓库覆盖区域列表")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/{warehouseId}/coverages")
    public ApiResult<List<CoverageVo>> listCoverages(@PathVariable Long warehouseId) {
        return ApiResult.ok(warehouseAdminService.listCoverages(warehouseId));
    }

    @Operation(summary = "新增覆盖区域（cityCode 空=全省通配）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/{warehouseId}/coverages")
    public ApiResult<CoverageVo> createCoverage(@PathVariable Long warehouseId,
                                                @Valid @RequestBody CoverageCreateRequest request) {
        return ApiResult.ok(warehouseAdminService.createCoverage(warehouseId, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "删除覆盖区域")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @DeleteMapping("/coverages/{coverageId}")
    public ApiResult<Void> deleteCoverage(@PathVariable Long coverageId) {
        warehouseAdminService.deleteCoverage(coverageId);
        return ApiResult.ok();
    }

    // ============ 运费模板 ============

    @Operation(summary = "运费模板列表")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/freight-templates")
    public ApiResult<List<FreightTemplateVo>> listTemplates() {
        return ApiResult.ok(freightTemplateService.list());
    }

    @Operation(summary = "新增运费模板")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/freight-templates")
    public ApiResult<FreightTemplateVo> createTemplate(@Valid @RequestBody FreightTemplateSaveRequest request) {
        return ApiResult.ok(freightTemplateService.create(request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "更新运费模板")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PutMapping("/freight-templates/{id}")
    public ApiResult<FreightTemplateVo> updateTemplate(@PathVariable Long id,
                                                       @Valid @RequestBody FreightTemplateSaveRequest request) {
        return ApiResult.ok(freightTemplateService.update(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "批量删除运费模板")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/freight-templates/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteTemplates(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(freightTemplateService.batchDelete(request.ids())));
    }

    // ============ 库存操作与查询 ============

    @Operation(summary = "采购/期初入库")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/stocks/purchase-in")
    public ApiResult<StockSnapshot> purchaseIn(@Valid @RequestBody StockPurchaseInRequest request) {
        return ApiResult.ok(warehouseStockFacade.purchaseIn(request.warehouseId(), request.skuId(), request.qty(),
                request.bizNo(), StpUtil.getLoginIdAsLong(), request.remark()));
    }

    @Operation(summary = "盘点调整（不得导致 physical < locked 或 available < 0）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/stocks/adjust")
    public ApiResult<StockSnapshot> adjust(@Valid @RequestBody StockAdjustRequest request) {
        return ApiResult.ok(warehouseStockFacade.adjustStock(request.warehouseId(), request.skuId(),
                request.deltaQty(), request.bizNo(), StpUtil.getLoginIdAsLong(), request.remark()));
    }

    @Operation(summary = "分仓实时库存分页查询（低库存预警 available <= threshold）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/stocks")
    public ApiResult<PageResultVo<WarehouseStockVo>> pageStocks(@RequestParam(required = false) Long warehouseId,
                                                                @RequestParam(required = false) Long skuId,
                                                                @RequestParam(required = false) Integer lowStockThreshold,
                                                                @RequestParam(required = false) Integer page,
                                                                @RequestParam(required = false) Integer size) {
        return ApiResult.ok(stockQueryService.pageStocks(warehouseId, skuId, lowStockThreshold, page, size));
    }

    @Operation(summary = "库存流水分页查询")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/stock-logs")
    public ApiResult<PageResultVo<StockLogVo>> pageLogs(@RequestParam(required = false) Long warehouseId,
                                                        @RequestParam(required = false) Long skuId,
                                                        @RequestParam(required = false) String logType,
                                                        @RequestParam(required = false) String bizNo,
                                                        @RequestParam(required = false) Integer page,
                                                        @RequestParam(required = false) Integer size) {
        return ApiResult.ok(stockQueryService.pageLogs(warehouseId, skuId, logType, bizNo, page, size));
    }

    // ============ 调拨单 ============

    @Operation(summary = "创建调拨单（status=WAIT_SHIP）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/transfers")
    public ApiResult<StockTransferVo> createTransfer(@Valid @RequestBody TransferCreateRequest request) {
        return ApiResult.ok(stockTransferService.create(request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "调拨单详情")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/transfers/{id}")
    public ApiResult<StockTransferVo> transferDetail(@PathVariable Long id) {
        return ApiResult.ok(stockTransferService.detail(id));
    }

    @Operation(summary = "调拨单分页列表")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/transfers")
    public ApiResult<PageResultVo<StockTransferVo>> pageTransfers(@RequestParam(required = false) String status,
                                                                  @RequestParam(required = false) Long fromWarehouseId,
                                                                  @RequestParam(required = false) Long toWarehouseId,
                                                                  @RequestParam(required = false) Integer page,
                                                                  @RequestParam(required = false) Integer size) {
        return ApiResult.ok(stockTransferService.page(status, fromWarehouseId, toWarehouseId, page, size));
    }

    @Operation(summary = "调出确认：WAIT_SHIP -> IN_TRANSIT（源仓扣减）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/transfers/{id}/ship")
    public ApiResult<StockTransferVo> ship(@PathVariable Long id) {
        return ApiResult.ok(stockTransferService.ship(id, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "入库确认：IN_TRANSIT -> COMPLETED（目标仓增加）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/transfers/{id}/receive")
    public ApiResult<StockTransferVo> receive(@PathVariable Long id) {
        return ApiResult.ok(stockTransferService.receive(id, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "取消调拨单：仅 WAIT_SHIP 可取消")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/transfers/{id}/cancel")
    public ApiResult<StockTransferVo> cancel(@PathVariable Long id) {
        return ApiResult.ok(stockTransferService.cancel(id, StpUtil.getLoginIdAsLong()));
    }
}
