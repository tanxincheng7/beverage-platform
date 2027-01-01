package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.beverage.platform.export.support.ExportExcelWriter;
import com.beverage.platform.sfa.support.WatermarkService;

/**
 * Kimi 红队 MINOR/MAJOR 回归单测：
 * 1) WatermarkService 对 4000×3000 大图源降采样到最长边 <=2000px 后水印并校验像素变化；
 * 2) Excel 公式注入防护跳过前导空白/控制字符（半角/全角空格、\t、\r、\n）后再判定 = + - @。
 */
class Sprint2FixUnitTest {

    @Test
    void watermarkSubsamplesLargeImageToMax2000AndPassesPixelVerification() throws Exception {
        BufferedImage big = new BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = big.createGraphics();
        try {
            g.setColor(new Color(190, 120, 70));
            g.fillRect(0, 0, 4000, 3000);
            g.setColor(new Color(40, 90, 160));
            for (int x = 0; x < 4000; x += 60) {
                g.fillRect(x, 0, 24, 3000);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(big, "jpg", out);
        byte[] original = out.toByteArray();

        WatermarkService service = new WatermarkService();
        assertEquals("jpg", service.detectImageExtension(original, "image/jpeg"));
        byte[] watermarked = service.renderWatermark(original, "jpg",
                "门店名 | 业务员 | 2027-01-01 10:00:00 | 121.550000,29.880000 | 距门店12米",
                "Store#1 | Salesman#2 | 2027-01-01 10:00:00 | 121.550000,29.880000 | 12m");
        assertTrue(watermarked.length > 0);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(watermarked));
        assertTrue(Math.max(decoded.getWidth(), decoded.getHeight()) <= 2000,
                "水印输出最长边必须 <= 2000px: " + decoded.getWidth() + "x" + decoded.getHeight());
        assertEquals(2000, decoded.getWidth());
        assertEquals(1500, decoded.getHeight());
        // 底部水印带像素确实变化（与缩小后的原图对比）
        BufferedImage resizedOriginal = ImageIO.read(new ByteArrayInputStream(original));
        int bw = resizedOriginal.getWidth() / 2;
        int bh = resizedOriginal.getHeight() / 2;
        BufferedImage down = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_RGB);
        Graphics2D dg = down.createGraphics();
        try {
            dg.drawImage(resizedOriginal, 0, 0, bw, bh, null);
        } finally {
            dg.dispose();
        }
        boolean changed = false;
        for (int y = bh - 30; y < bh && !changed; y += 3) {
            for (int x = 0; x < bw; x += 10) {
                if (down.getRGB(x, y) != decoded.getRGB(x, y)) {
                    changed = true;
                    break;
                }
            }
        }
        assertTrue(changed, "水印后底部区域像素必须发生变化");
    }

    @Test
    void escapeFormulaSkipsLeadingWhitespaceAndControlCharsBeforeDangerousPrefix() {
        assertEquals("' =1+1", ExportExcelWriter.escapeFormula(" =1+1"));
        assertEquals("'\n=SUM(A1)", ExportExcelWriter.escapeFormula("\n=SUM(A1)"));
        assertEquals("'\u3000+1", ExportExcelWriter.escapeFormula("\u3000+1"));
        assertEquals("'\t@cmd", ExportExcelWriter.escapeFormula("\t@cmd"));
        assertEquals("'\r-1", ExportExcelWriter.escapeFormula("\r-1"));
        assertEquals("normal", ExportExcelWriter.escapeFormula("normal"));
        assertEquals("  normal", ExportExcelWriter.escapeFormula("  normal"));
        assertEquals("", ExportExcelWriter.escapeFormula(""));
        assertEquals(null, ExportExcelWriter.escapeFormula(null));
    }
}
