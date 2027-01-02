package com.beverage.platform.customer.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.customer.dto.SalesmanOptionVo;

/**
 * 后台业务员下拉目录（只读）：启用状态（status=ENABLED）且具备 SALESMAN 角色的用户。
 * 说明：V1~V11 不存在 sys_user.is_salesman 列，业务员身份以 sys_user_role + sys_role(code=SALESMAN) 与
 * SalesmanAssignService 的校验口径保持一致；负责区域取 sys_user.sales_region_code。
 */
@Service
public class SalesmanDirectoryService {

    private final JdbcTemplate jdbcTemplate;

    public SalesmanDirectoryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<SalesmanOptionVo> listEnabledSalesmen() {
        return jdbcTemplate.query("""
                SELECT DISTINCT u.id, u.nickname, u.sales_region_code, u.phone
                  FROM sys_user u
                  JOIN sys_user_role ur ON ur.user_id = u.id
                  JOIN sys_role r ON r.id = ur.role_id AND r.status = 1 AND r.deleted = 0
                 WHERE u.status = 'ENABLED' AND u.deleted = 0 AND r.code = ?
                 ORDER BY u.id ASC
                """, (rs, i) -> new SalesmanOptionVo(
                        rs.getLong("id"),
                        rs.getString("nickname"),
                        rs.getString("sales_region_code"),
                        MaskUtils.maskPhone(rs.getString("phone"))),
                RoleCode.SALESMAN.name());
    }
}
