package com.beverage.platform.dist.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.constant.BusinessConstants;
import com.beverage.platform.common.enums.CommissionClawbackPolicy;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.dto.DistConfigVo;
import com.beverage.platform.dist.dto.UpdateDistConfigRequest;
import com.beverage.platform.dist.error.DistErrorCode;
import com.beverage.platform.dist.support.DistConfigReader;

@Service
public class DistConfigService {

    private final DistConfigReader configReader;

    public DistConfigService(DistConfigReader configReader) {
        this.configReader = configReader;
    }

    public DistConfigVo get() {
        return new DistConfigVo(configReader.maxCommissionLevel(), configReader.clawbackPolicy().name());
    }

    @Transactional
    public DistConfigVo update(UpdateDistConfigRequest request) {
        if (request == null || (request.maxCommissionLevel() == null
                && (request.commissionClawbackPolicy() == null || request.commissionClawbackPolicy().isBlank()))) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "至少提供 maxCommissionLevel 或 commissionClawbackPolicy");
        }
        if (request.maxCommissionLevel() != null) {
            int level = request.maxCommissionLevel();
            if (level < 1 || level > DistConfigReader.HARD_MAX_COMMISSION_LEVEL) {
                throw new BizException(DistErrorCode.LEVEL_EXCEEDS_HARD_CAP);
            }
            configReader.update(BusinessConstants.ConfigKey.MAX_COMMISSION_LEVEL, String.valueOf(level));
        }
        if (request.commissionClawbackPolicy() != null && !request.commissionClawbackPolicy().isBlank()) {
            CommissionClawbackPolicy policy;
            try {
                policy = CommissionClawbackPolicy.valueOf(request.commissionClawbackPolicy().trim());
            } catch (RuntimeException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "commissionClawbackPolicy 仅支持 PROPORTIONAL/FULL_ORDER");
            }
            configReader.update(BusinessConstants.ConfigKey.COMMISSION_CLAWBACK_POLICY, policy.name());
        }
        return get();
    }
}
