package com.beverage.platform.sfa.controller;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.sfa.dto.CoordinateSubmitRequest;
import com.beverage.platform.sfa.dto.CoordinateSubmitVo;
import com.beverage.platform.sfa.dto.VisitDashboardVo;
import com.beverage.platform.sfa.dto.VisitVo;
import com.beverage.platform.sfa.service.StoreCoordinateService;
import com.beverage.platform.sfa.service.VisitService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "SFA 业务员拜访打卡与门店首次坐标提报")
@RestController
@RequestMapping("/api/v1/sfa")
@SaCheckRole("SALESMAN")
public class SfaController {

    private final VisitService visitService;
    private final StoreCoordinateService coordinateService;

    public SfaController(VisitService visitService, StoreCoordinateService coordinateService) {
        this.visitService = visitService;
        this.coordinateService = coordinateService;
    }

    @Operation(summary = "门店首次坐标提报（仅门店归属业务员；已锁坐标 409 COMMON_409_001）")
    @PostMapping("/stores/{storeId}/coordinate-submit")
    public ApiResult<CoordinateSubmitVo> submitCoordinate(@PathVariable Long storeId,
                                                          @RequestBody(required = false) CoordinateSubmitRequest request) {
        return ApiResult.ok(coordinateService.submit(StpUtil.getLoginIdAsLong(), storeId,
                request == null ? null : request.lng(), request == null ? null : request.lat()));
    }

    @Operation(summary = "拜访打卡（multipart；后端服务器时间水印；同日同店幂等）")
    @PostMapping(value = "/visits/check-in", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<VisitVo> checkIn(@RequestParam Long storeId,
                                      @RequestParam(required = false) BigDecimal lng,
                                      @RequestParam(required = false) BigDecimal lat,
                                      @RequestParam(required = false) String coordinateSource,
                                      @RequestParam(required = false) String clientType,
                                      @RequestParam(required = false) String abnormalReason,
                                      @RequestParam(required = false) BigDecimal storeLng,
                                      @RequestParam(required = false) BigDecimal storeLat,
                                      @RequestPart(value = "photo", required = false) MultipartFile photo) {
        byte[] bytes = null;
        String contentType = null;
        if (photo != null) {
            contentType = photo.getContentType();
            try {
                bytes = photo.getBytes();
            } catch (IOException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "照片读取失败");
            }
        }
        return ApiResult.ok(visitService.checkIn(StpUtil.getLoginIdAsLong(), storeId, lng, lat, coordinateSource,
                clientType, abnormalReason, storeLng, storeLat, contentType, bytes));
    }

    @Operation(summary = "本人拜访记录")
    @GetMapping("/visits/mine")
    public ApiResult<List<VisitVo>> myVisits(@RequestParam(required = false) String status) {
        return ApiResult.ok(visitService.listMine(StpUtil.getLoginIdAsLong(), status));
    }

    @Operation(summary = "本人拜访汇总看板（名下门店数/本月拜访数/异常待审数）")
    @GetMapping("/visits/dashboard")
    public ApiResult<VisitDashboardVo> dashboard() {
        return ApiResult.ok(visitService.dashboard(StpUtil.getLoginIdAsLong()));
    }
}
