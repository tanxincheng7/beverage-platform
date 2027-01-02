package com.beverage.platform.export.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.export.support.ExportExcelWriter;

/**
 * 导出并发信号量单测：最多 2 个并发导出，第 3 个在等待窗口后快速失败返回 COMMON_429_001，释放后可继续导出。
 */
class ExportConcurrencyLimitTest {

    @Test
    void thirdConcurrentExportFailsFastWithRateLimitedAndReleasesPermits() throws Exception {
        ExportService service = new ExportService(mock(JdbcTemplate.class), mock(ExportExcelWriter.class), 2);
        CountDownLatch bothEntered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Runnable blockingExport = () -> service.runWithExportPermit(() -> {
                bothEntered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new byte[] {1};
            });
            Future<?> first = pool.submit(blockingExport);
            Future<?> second = pool.submit(blockingExport);
            assertTrue(bothEntered.await(5, TimeUnit.SECONDS), "前两个导出应获得并发许可");

            BizException busy = assertThrows(BizException.class,
                    () -> service.runWithExportPermit(() -> new byte[] {3}));
            assertEquals("COMMON_429_001", busy.getErrorCode().code());
            assertEquals(429, busy.getErrorCode().httpStatus());

            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            byte[] afterRelease = service.runWithExportPermit(() -> new byte[] {9});
            assertEquals(9, afterRelease[0]);
        } finally {
            release.countDown();
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
