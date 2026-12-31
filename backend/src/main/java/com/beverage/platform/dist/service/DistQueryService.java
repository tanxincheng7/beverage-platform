package com.beverage.platform.dist.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.dist.assembler.DistAssembler;
import com.beverage.platform.dist.dto.CommissionAccountVo;
import com.beverage.platform.dist.dto.CommissionLedgerVo;
import com.beverage.platform.dist.dto.RelationVo;
import com.beverage.platform.dist.dto.TeamNodeVo;
import com.beverage.platform.dist.dto.TeamVo;
import com.beverage.platform.dist.dto.WithdrawVo;
import com.beverage.platform.dist.entity.CommissionAccount;
import com.beverage.platform.dist.entity.CommissionWithdraw;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.entity.DistRelation;
import com.beverage.platform.dist.mapper.CommissionWithdrawMapper;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;
import com.beverage.platform.dist.mapper.DistRelationMapper;

import tools.jackson.databind.json.JsonMapper;

@Service
public class DistQueryService {

    private final DistTreeService treeService;
    private final DistRelationMapper relationMapper;
    private final CommissionAccountService accountService;
    private final DistCommissionLedgerMapper ledgerMapper;
    private final CommissionWithdrawMapper withdrawMapper;
    private final JsonMapper jsonMapper;

    public DistQueryService(DistTreeService treeService, DistRelationMapper relationMapper,
                            CommissionAccountService accountService, DistCommissionLedgerMapper ledgerMapper,
                            CommissionWithdrawMapper withdrawMapper, JsonMapper jsonMapper) {
        this.treeService = treeService;
        this.relationMapper = relationMapper;
        this.accountService = accountService;
        this.ledgerMapper = ledgerMapper;
        this.withdrawMapper = withdrawMapper;
        this.jsonMapper = jsonMapper;
    }

    public List<RelationVo> listRelations() {
        return treeService.listAll().stream().map(RelationVo::from).toList();
    }

    public TeamVo myTeam(Long userId) {
        DistRelation node = userId == null ? null : relationMapper.selectByUserId(userId);
        if (node == null) {
            return new TeamVo(List.of(), List.of());
        }
        List<TeamNodeVo> direct = new ArrayList<>();
        List<TeamNodeVo> indirect = new ArrayList<>();
        for (DistRelation child : relationMapper.selectChildren(node.getId())) {
            direct.add(new TeamNodeVo(child.getId(), child.getUserId(), child.getDepth(), child.getStatus()));
            for (DistRelation grand : relationMapper.selectChildren(child.getId())) {
                indirect.add(new TeamNodeVo(grand.getId(), grand.getUserId(), grand.getDepth(), grand.getStatus()));
            }
        }
        return new TeamVo(direct, indirect);
    }

    public CommissionAccountVo myAccount(Long userId) {
        CommissionAccount account = accountService.getByUserId(userId);
        return DistAssembler.toAccountVo(account, userId);
    }

    public List<CommissionLedgerVo> myLedger(Long userId, String status, String entryType) {
        LambdaQueryWrapper<DistCommissionLedger> wrapper = new LambdaQueryWrapper<DistCommissionLedger>()
                .eq(DistCommissionLedger::getUserId, userId)
                .orderByDesc(DistCommissionLedger::getId)
                .last("LIMIT 200");
        if (status != null && !status.isBlank()) {
            wrapper.eq(DistCommissionLedger::getStatus, status.trim());
        }
        if (entryType != null && !entryType.isBlank()) {
            wrapper.eq(DistCommissionLedger::getEntryType, entryType.trim());
        }
        return ledgerMapper.selectList(wrapper).stream().map(CommissionLedgerVo::from).toList();
    }

    public List<WithdrawVo> myWithdraws(Long userId) {
        return withdrawMapper.selectList(new LambdaQueryWrapper<CommissionWithdraw>()
                        .eq(CommissionWithdraw::getUserId, userId)
                        .orderByDesc(CommissionWithdraw::getId))
                .stream().map(w -> DistAssembler.toWithdrawVo(w, jsonMapper)).toList();
    }
}
