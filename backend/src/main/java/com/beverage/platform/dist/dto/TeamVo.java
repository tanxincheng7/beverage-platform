package com.beverage.platform.dist.dto;

import java.util.List;

/** 个人团队视图（direct=直接推荐，indirect=间推） */
public record TeamVo(
        List<TeamNodeVo> direct,
        List<TeamNodeVo> indirect) {
}
