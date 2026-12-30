package com.beverage.platform.customer.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.enums.CustomerAuditBizType;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.enums.StoreMemberStatus;
import com.beverage.platform.common.enums.StoreStaffPermission;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.customer.assembler.StoreAssembler;
import com.beverage.platform.customer.dto.AddMemberRequest;
import com.beverage.platform.customer.dto.MemberVo;
import com.beverage.platform.customer.dto.UpdateMemberRequest;
import com.beverage.platform.customer.entity.StoreMember;
import com.beverage.platform.customer.error.StoreErrorCode;
import com.beverage.platform.customer.mapper.StoreMemberMapper;

/**
 * 门店子账号（STAFF）管理：仅本店启用 OWNER 可操作（StoreAccessGuard 二次校验路径 storeId）。
 */
@Service
public class StoreMemberService {

    private static final Logger log = LoggerFactory.getLogger(StoreMemberService.class);
    private final StoreMemberMapper storeMemberMapper;
    private final StoreAccessGuard storeAccessGuard;
    private final CurrentUserContextFacade currentUserContextFacade;
    private final CustomerAuditService customerAuditService;

    public StoreMemberService(StoreMemberMapper storeMemberMapper,
                              StoreAccessGuard storeAccessGuard,
                              CurrentUserContextFacade currentUserContextFacade,
                              CustomerAuditService customerAuditService) {
        this.storeMemberMapper = storeMemberMapper;
        this.storeAccessGuard = storeAccessGuard;
        this.currentUserContextFacade = currentUserContextFacade;
        this.customerAuditService = customerAuditService;
    }

    public List<MemberVo> listMembers(Long storeId) {
        storeAccessGuard.requireOwnerOfStore(storeId);
        return storeMemberMapper.selectList(new LambdaQueryWrapper<StoreMember>()
                        .eq(StoreMember::getStoreId, storeId)
                        .orderByAsc(StoreMember::getId))
                .stream()
                .map(this::toVo)
                .toList();
    }

    /** 新增/绑定 STAFF 手机号 */
    @Transactional
    public MemberVo addStaff(Long storeId, AddMemberRequest request) {
        storeAccessGuard.requireOwnerOfStore(storeId);
        Long operatorId = currentUserContextFacade.currentUserId();
        List<String> permissions = normalizePermissions(request.permissions());

        String phone = request.phone().trim();
        Long targetUserId = currentUserContextFacade.findEnabledUserIdByPhone(phone);
        if (targetUserId == null) {
            throw new BizException(StoreErrorCode.TARGET_USER_NOT_FOUND);
        }
        Long existing = storeMemberMapper.selectCount(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getUserId, targetUserId));
        if (existing != null && existing > 0) {
            throw new BizException(StoreErrorCode.MEMBER_ALREADY_EXISTS);
        }
        StoreMember member = new StoreMember();
        member.setId(IdWorker.getId());
        member.setStoreId(storeId);
        member.setUserId(targetUserId);
        member.setMemberRole(StoreMemberRole.STAFF.name());
        member.setPermissions(String.join(",", permissions));
        member.setIsDefault(0);
        member.setStatus(StoreMemberStatus.ENABLED.name());
        member.setCreateBy(operatorId);
        try {
            storeMemberMapper.insert(member);
        } catch (DuplicateKeyException e) {
            // 并发下先查后插仍可能命中 uk_store_member(store_id, user_id)，统一转换为契约错误码
            throw new BizException(StoreErrorCode.MEMBER_ALREADY_EXISTS);
        }

        customerAuditService.record(CustomerAuditBizType.MEMBER_ADD, storeId, targetUserId, operatorId,
                Map.of("memberId", member.getId(), "permissions", permissions));
        log.info("store staff added storeId={} memberId={} operator={} targetPhone={}",
                storeId, member.getId(), operatorId, MaskUtils.maskPhone(phone));
        return toVo(storeMemberMapper.selectById(member.getId()));
    }

    /** 启用/禁用 STAFF 与权限位设置：OWNER 成员不可修改；条件更新校验影响行数 == 1 */
    @Transactional
    public MemberVo updateMember(Long storeId, Long memberId, UpdateMemberRequest request) {
        storeAccessGuard.requireOwnerOfStore(storeId);
        Long operatorId = currentUserContextFacade.currentUserId();
        StoreMember existing = memberId == null ? null : storeMemberMapper.selectById(memberId);
        if (existing == null || !storeId.equals(existing.getStoreId())) {
            throw new BizException(StoreErrorCode.MEMBER_NOT_FOUND);
        }
        if (StoreMemberRole.OWNER.name().equals(existing.getMemberRole())) {
            throw new BizException(StoreErrorCode.OWNER_MEMBER_IMMUTABLE);
        }
        if (request.status() == null && request.permissions() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "status 与 permissions 至少提供一个");
        }
        String newStatus = null;
        if (request.status() != null) {
            newStatus = request.status().trim();
            if (!StoreMemberStatus.ENABLED.name().equals(newStatus) && !StoreMemberStatus.DISABLED.name().equals(newStatus)) {
                throw new BizException(StoreErrorCode.INVALID_MEMBER_STATUS);
            }
        }
        String newPermissions = null;
        if (request.permissions() != null) {
            newPermissions = String.join(",", normalizePermissions(request.permissions()));
        }

        LambdaUpdateWrapper<StoreMember> update = new LambdaUpdateWrapper<StoreMember>()
                .eq(StoreMember::getId, memberId)
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getMemberRole, StoreMemberRole.STAFF.name())
                .set(newStatus != null, StoreMember::getStatus, newStatus)
                .set(newPermissions != null, StoreMember::getPermissions, newPermissions)
                .set(StoreMember::getUpdateBy, operatorId);
        int affected = storeMemberMapper.update(null, update);
        if (affected != 1) {
            throw new BizException(StoreErrorCode.OWNER_MEMBER_IMMUTABLE);
        }

        StoreMember updated = storeMemberMapper.selectById(memberId);
        customerAuditService.record(CustomerAuditBizType.MEMBER_UPDATE, storeId, updated.getUserId(), operatorId,
                Map.of("memberId", memberId, "status", updated.getStatus(), "permissions", updated.getPermissions()));
        log.info("store member updated storeId={} memberId={} status={} operator={}",
                storeId, memberId, updated.getStatus(), operatorId);
        return toVo(updated);
    }

    private List<String> normalizePermissions(List<String> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return List.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String permission : permissions) {
            String code = permission == null ? "" : permission.trim();
            if (!StoreStaffPermission.isValid(code)) {
                throw new BizException(StoreErrorCode.INVALID_PERMISSION);
            }
            result.add(code);
        }
        return List.copyOf(result);
    }

    private MemberVo toVo(StoreMember member) {
        return StoreAssembler.toMember(member, currentUserContextFacade.findUserBrief(member.getUserId()));
    }
}
