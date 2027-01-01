package com.beverage.platform.dist.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.dist.error.DistErrorCode;

/**
 * 组织树变更分布式锁模板：
 * 在**同一 JDBC 连接**执行 GET_LOCK('dist:relation:tree', 10) → 事务内执行树迁移 SQL → 无论成功失败均在 finally/事务完成后 RELEASE_LOCK。
 * 若已处于外层事务（如离职交接），锁连接保持打开并注册 TransactionSynchronization，
 * 直到外层事务 commit/rollback 完成后才释放锁并关闭连接，避免“锁已释放但树变更未提交”的并发窗口。
 */
@Component
public class DistTreeExecutor {

    public static final String TREE_LOCK_NAME = "dist:relation:tree";
    private static final int LOCK_WAIT_SECONDS = 10;

    private final DataSource dataSource;
    private final TransactionTemplate transactionTemplate;

    public DistTreeExecutor(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.dataSource = dataSource;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    public <T> T withTreeLock(Supplier<T> action) {
        Connection lockConnection = null;
        boolean handedOff = false;
        try {
            lockConnection = dataSource.getConnection();
            boolean acquired = false;
            try (PreparedStatement lockStmt = lockConnection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
                lockStmt.setString(1, TREE_LOCK_NAME);
                lockStmt.setInt(2, LOCK_WAIT_SECONDS);
                try (ResultSet rs = lockStmt.executeQuery()) {
                    acquired = rs.next() && rs.getInt(1) == 1;
                }
            }
            if (!acquired) {
                throw new BizException(DistErrorCode.TREE_LOCK_TIMEOUT);
            }
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                final Connection held = lockConnection;
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        releaseAndClose(held);
                    }
                });
                handedOff = true;
                return transactionTemplate.execute(status -> action.get());
            }
            try {
                return transactionTemplate.execute(status -> action.get());
            } finally {
                releaseAndClose(lockConnection);
                handedOff = true;
            }
        } catch (SQLException e) {
            throw new BizException(DistErrorCode.TREE_LOCK_TIMEOUT);
        } finally {
            if (!handedOff && lockConnection != null) {
                releaseAndClose(lockConnection);
            }
        }
    }

    private static void releaseAndClose(Connection connection) {
        try {
            try (PreparedStatement releaseStmt = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                releaseStmt.setString(1, TREE_LOCK_NAME);
                try (ResultSet rs = releaseStmt.executeQuery()) {
                    if (rs.next()) {
                        rs.getInt(1);
                    }
                }
            } catch (SQLException ignored) {
                // 锁随连接关闭自动释放；此处忽略释放异常但不影响主流程
            }
        } finally {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // 连接关闭异常忽略
            }
        }
    }
}
