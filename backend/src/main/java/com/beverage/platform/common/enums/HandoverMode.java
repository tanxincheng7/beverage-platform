package com.beverage.platform.common.enums;

/**
 * 交接模式：RESIGNATION 整人离职交接（可迁移组织子树并停用离职节点）；
 * PARTIAL_STORE_TRANSFER 部分门店划转（仅迁移门店归属，绝不修改组织树与人员节点状态）。
 */
public enum HandoverMode {
    RESIGNATION,
    PARTIAL_STORE_TRANSFER
}
