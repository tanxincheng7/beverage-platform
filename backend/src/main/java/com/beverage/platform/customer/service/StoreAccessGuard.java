package com.beverage.platform.customer.service;

import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.enums.StoreMemberStatus;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.customer.entity.StoreMember;
import com.beverage.platform.customer.mapper.StoreMemberMapper;

/**
 * 门店归属守卫：按“路径 storeId + 当前登录用户”实时查询 biz_store_member，绝不信任请求体字段。
 */
@Component
public class StoreAccessGuard {

    private final StoreMemberMapper storeMemberMapper;
    private final CurrentUserContextFacade currentUserContextFacade;

    public StoreAccessGuard(StoreMemberMapper storeMemberMapper,
                            CurrentUserContextFacade currentUserContextFacade) {
        this.storeMemberMapper = storeMemberMapper;
        this.currentUserContextFacade = currentUserContextFacade;
    }

    /**
     * 要求当前登录用户是 storeId 的启用 OWNER：
     * 非成员/成员被禁用 -> AUTH_403_003；是 STAFF -> AUTH_403_002。
     */
    public void requireOwnerOfStore(Long storeId) {
        Long userId = currentUserContextFacade.currentUserId();
        StoreMember member = findMembership(storeId, userId);
        if (member == null || !StoreMemberStatus.ENABLED.name().equals(member.getStatus())) {
            throw new BizException(AuthErrorCode.NOT_STORE_MEMBER);
        }
        if (!StoreMemberRole.OWNER.name().equals(member.getMemberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
    }

    public StoreMember findMembership(Long storeId, Long userId) {
        if (storeId == null || userId == null) {
            return null;
        }
        return storeMemberMapper.selectOne(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getUserId, userId)
                .last("LIMIT 1"));
    }
}
