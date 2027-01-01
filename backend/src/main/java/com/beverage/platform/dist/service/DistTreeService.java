package com.beverage.platform.dist.service;

import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.entity.DistRelation;
import com.beverage.platform.dist.error.DistErrorCode;
import com.beverage.platform.dist.mapper.DistRelationMapper;
import com.beverage.platform.dist.support.DistConstants;
import com.beverage.platform.dist.support.DistTreeExecutor;

/**
 * 分销组织物化路径树：路径约定 root ancestor_path='/' depth=0；子节点 ancestor_path=parent.ancestor_path+parent.id+'/'；
 * 组织树不限深度；树结构变更统一经 DistTreeExecutor 在同一 JDBC 连接 GET_LOCK('dist:relation:tree',10)/finally RELEASE_LOCK。
 * 树结构读取在锁内使用当前读（FOR UPDATE），避免外层 REPEATABLE_READ 事务读取陈旧树快照。
 */
@Service
public class DistTreeService {

    private static final Set<String> NODE_TYPES = Set.of(DistConstants.NODE_TYPE_USER,
            DistConstants.NODE_TYPE_INTERNAL, DistConstants.NODE_TYPE_PROMOTER, DistConstants.NODE_TYPE_STORE);
    private static final int MAX_ANCESTOR_PATH_LENGTH = 2048;

    private final DistRelationMapper relationMapper;
    private final DistTreeExecutor treeExecutor;
    private final JdbcTemplate jdbcTemplate;

    public DistTreeService(DistRelationMapper relationMapper, DistTreeExecutor treeExecutor,
                           JdbcTemplate jdbcTemplate) {
        this.relationMapper = relationMapper;
        this.treeExecutor = treeExecutor;
        this.jdbcTemplate = jdbcTemplate;
    }

    public DistRelation createNode(Long userId, Long parentId, String nodeType, Long operatorId) {
        if (userId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "userId 不能为空");
        }
        String type = nodeType == null || nodeType.isBlank() ? DistConstants.NODE_TYPE_USER : nodeType.trim();
        if (!NODE_TYPES.contains(type)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "nodeType 不合法");
        }
        return treeExecutor.withTreeLock(() -> {
            if (relationMapper.selectByUserIdForUpdate(userId) != null) {
                throw new BizException(CommonErrorCode.CONFLICT, "该用户已存在分销关系节点");
            }
            DistRelation parent = null;
            if (parentId != null) {
                parent = relationMapper.selectByRelationIdForUpdate(parentId);
                if (parent == null) {
                    throw new BizException(DistErrorCode.RELATION_NOT_FOUND);
                }
            }
            DistRelation node = new DistRelation();
            long id = IdWorker.getId();
            node.setId(id);
            node.setUserId(userId);
            if (parent == null) {
                node.setParentId(null);
                node.setAncestorPath("/");
                node.setDepth(0);
            } else {
                node.setParentId(parent.getId());
                String path = parent.getAncestorPath() + parent.getId() + "/";
                validateAncestorPathLength(path);
                node.setAncestorPath(path);
                node.setDepth(parent.getDepth() + 1);
            }
            node.setNodeType(type);
            node.setStatus(DistConstants.NODE_STATUS_ACTIVE);
            node.setCreateBy(operatorId);
            node.setUpdateBy(operatorId);
            relationMapper.insert(node);
            return relationMapper.selectByRelationId(id);
        });
    }

    public DistRelation reparent(Long nodeId, Long newParentId, Long operatorId) {
        if (nodeId == null) {
            throw new BizException(DistErrorCode.RELATION_NOT_FOUND);
        }
        return treeExecutor.withTreeLock(() -> {
            DistRelation moved = relationMapper.selectByRelationIdForUpdate(nodeId);
            if (moved == null) {
                throw new BizException(DistErrorCode.RELATION_NOT_FOUND);
            }
            DistRelation newParent = null;
            if (newParentId != null) {
                newParent = relationMapper.selectByRelationIdForUpdate(newParentId);
                if (newParent == null) {
                    throw new BizException(DistErrorCode.RELATION_NOT_FOUND);
                }
                if (createsCycle(moved, newParent)) {
                    throw new BizException(DistErrorCode.TREE_CYCLE);
                }
                String newMovedPath = newParent.getAncestorPath() + newParent.getId() + "/";
                validateAncestorPathLength(newMovedPath);
                String oldFullPath = moved.getAncestorPath() + moved.getId() + "/";
                String newFullPath = newMovedPath + moved.getId() + "/";
                int maxDescendantSuffix = jdbcTemplate.queryForObject("""
                        SELECT COALESCE(MAX(CHAR_LENGTH(ancestor_path) - CHAR_LENGTH(?)), 0)
                          FROM biz_dist_relation
                         WHERE ancestor_path LIKE CONCAT(?, '%')
                        """, Integer.class, oldFullPath, oldFullPath);
                if (newFullPath.length() + maxDescendantSuffix > MAX_ANCESTOR_PATH_LENGTH) {
                    throw new BizException(DistErrorCode.RELATION_PATH_TOO_LONG);
                }
            }
            moveInternal(moved, newParent, operatorId);
            return relationMapper.selectByRelationId(nodeId);
        });
    }

    private static void validateAncestorPathLength(String path) {
        if (path == null || path.length() > MAX_ANCESTOR_PATH_LENGTH) {
            throw new BizException(DistErrorCode.RELATION_PATH_TOO_LONG);
        }
    }

    public List<DistRelation> listAll() {
        return relationMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DistRelation>()
                .orderByAsc(DistRelation::getDepth)
                .orderByAsc(DistRelation::getId));
    }

    public DistRelation findByUserId(Long userId) {
        return relationMapper.selectByUserId(userId);
    }

    public record HandoverMoveResult(Long fromRelationNodeId, Long toRelationNodeId, List<Long> movedNodeIds,
                                     boolean moved, String fromNodeStatus) {
    }

    /**
     * 离职交接关系树迁移：将 from 的整棵子树挂到 to 节点下（to 无节点时先建根节点），from 节点置 DISABLED；
     * 防环（to 不得位于 from 子树内），迁后所有后代保持连通无孤儿。
     */
    public HandoverMoveResult moveSubtreeForHandover(Long fromUserId, Long toUserId, Long operatorId) {
        return treeExecutor.withTreeLock(() -> {
            DistRelation from = fromUserId == null ? null : relationMapper.selectByUserIdForUpdate(fromUserId);
            if (from == null) {
                return new HandoverMoveResult(null, null, List.of(), false, null);
            }
            DistRelation to = relationMapper.selectByUserIdForUpdate(toUserId);
            if (to == null) {
                long toNodeId = IdWorker.getId();
                DistRelation root = new DistRelation();
                root.setId(toNodeId);
                root.setUserId(toUserId);
                root.setParentId(null);
                root.setAncestorPath("/");
                root.setDepth(0);
                root.setNodeType(DistConstants.NODE_TYPE_USER);
                root.setStatus(DistConstants.NODE_STATUS_ACTIVE);
                root.setCreateBy(operatorId);
                root.setUpdateBy(operatorId);
                relationMapper.insert(root);
                to = relationMapper.selectByRelationIdForUpdate(toNodeId);
            }
            String oldFullPath = from.getAncestorPath() + from.getId() + "/";
            if (createsCycle(from, to)) {
                throw new BizException(DistErrorCode.TREE_CYCLE, "接收业务员位于离职业务员组织子树内，禁止迁移");
            }
            String newMovedPath = to.getAncestorPath() + to.getId() + "/";
            String newFullPath = newMovedPath + from.getId() + "/";
            int maxDescendantSuffix = jdbcTemplate.queryForObject("""
                    SELECT COALESCE(MAX(CHAR_LENGTH(ancestor_path) - CHAR_LENGTH(?)), 0)
                      FROM biz_dist_relation
                     WHERE ancestor_path LIKE CONCAT(?, '%')
                    """, Integer.class, oldFullPath, oldFullPath);
            if (newMovedPath.length() > MAX_ANCESTOR_PATH_LENGTH
                    || newFullPath.length() + maxDescendantSuffix > MAX_ANCESTOR_PATH_LENGTH) {
                throw new BizException(DistErrorCode.RELATION_PATH_TOO_LONG);
            }
            List<Long> movedIds = relationMapper.selectSubtreeIdsForUpdate(from.getId(), oldFullPath);
            if (!to.getId().equals(from.getParentId())) {
                moveInternal(from, to, operatorId);
            }
            jdbcTemplate.update(
                    "UPDATE biz_dist_relation SET status = ?, update_by = ?, update_time = NOW() WHERE id = ?",
                    DistConstants.NODE_STATUS_DISABLED, operatorId, from.getId());
            return new HandoverMoveResult(from.getId(), to.getId(), movedIds, true,
                    DistConstants.NODE_STATUS_DISABLED);
        });
    }

    private static boolean createsCycle(DistRelation moved, DistRelation newParent) {
        if (newParent == null) {
            return false;
        }
        if (newParent.getId().equals(moved.getId())) {
            return true;
        }
        if (newParent.getAncestorPath() == null) {
            return false;
        }
        String oldFullPath = moved.getAncestorPath() + moved.getId() + "/";
        return newParent.getAncestorPath().startsWith(oldFullPath);
    }

    private void moveInternal(DistRelation moved, DistRelation newParent, Long operatorId) {
        if (newParent == null) {
            // 分支 B：迁为根节点（先更新后代，再更新节点自身）
            jdbcTemplate.update("""
                    UPDATE biz_dist_relation AS C
                      JOIN biz_dist_relation AS B ON B.id = ?
                       SET C.ancestor_path = CONCAT('/', B.id, '/',
                                                   SUBSTRING(C.ancestor_path,
                                                             CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1)),
                           C.depth = C.depth - B.depth,
                           C.update_time = NOW()
                     WHERE C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%')
                    """, moved.getId());
            jdbcTemplate.update("""
                    UPDATE biz_dist_relation
                       SET parent_id = NULL, ancestor_path = '/', depth = 0,
                           update_by = ?, update_time = NOW()
                     WHERE id = ?
                    """, operatorId, moved.getId());
            return;
        }
        // 分支 A：挂到新父 NP 下（先更新后代，再单独更新节点 B 自身）
        jdbcTemplate.update("""
                UPDATE biz_dist_relation AS C
                  JOIN biz_dist_relation AS B ON B.id = ?
                  JOIN biz_dist_relation AS NP ON NP.id = ?
                   SET C.ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/',
                                               SUBSTRING(C.ancestor_path,
                                                         CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1)),
                       C.depth = C.depth + (NP.depth + 1 - B.depth),
                       C.update_time = NOW()
                 WHERE C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%')
                """, moved.getId(), newParent.getId());
        jdbcTemplate.update("""
                UPDATE biz_dist_relation AS B
                  JOIN biz_dist_relation AS NP ON NP.id = ?
                   SET B.parent_id = NP.id,
                       B.ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/'),
                       B.depth = NP.depth + 1,
                       B.update_by = ?,
                       B.update_time = NOW()
                 WHERE B.id = ?
                """, newParent.getId(), operatorId, moved.getId());
    }
}
