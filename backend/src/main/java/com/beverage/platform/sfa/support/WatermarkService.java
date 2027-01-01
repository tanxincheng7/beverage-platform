package com.beverage.platform.sfa.support;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;

/**
 * Java2D 后端时间戳水印：
 * 仅接受 JPEG/PNG 魔数；处理 JPEG EXIF Orientation；在图片底部绘制半透明黑底白字；
 * 无 CJK 字体的容器环境自动回退 ASCII/系统逻辑字体不抛异常；重编码 JPEG 并校验尺寸与像素发生变化。
 */
@Service
public class WatermarkService {

    private static final Logger log = LoggerFactory.getLogger(WatermarkService.class);
    private static final int MAX_PIXELS = 60_000_000;
    private static final int MAX_OUTPUT_SIDE = 2000;

    private static volatile String cachedCjkFamily;
    private static volatile boolean cjkFamilyResolved;

    public String detectImageExtension(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            throw new BizException(com.beverage.platform.sfa.error.SfaErrorCode.PHOTO_MISSING);
        }
        if (bytes.length > SfaConstants.MAX_PHOTO_BYTES) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "照片大小不能超过 5MB");
        }
        String ct = contentType == null ? "" : contentType.trim().toLowerCase();
        boolean jpegMagic = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
        boolean pngMagic = bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && (bytes[1] & 0xFF) == 0x50
                && (bytes[2] & 0xFF) == 0x4E && (bytes[3] & 0xFF) == 0x47
                && (bytes[4] & 0xFF) == 0x0D && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A && (bytes[7] & 0xFF) == 0x0A;
        if (jpegMagic && ("image/jpeg".equals(ct) || "image/jpg".equals(ct))) {
            return "jpg";
        }
        if (pngMagic && "image/png".equals(ct)) {
            return "png";
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, "仅允许上传 JPEG/PNG 图片");
    }

    public byte[] renderWatermark(byte[] originalBytes, String extension, String cjkText, String asciiText) {
        BufferedImage decoded = decodeImage(originalBytes);
        int orientation = "jpg".equals(extension) ? readExifOrientation(originalBytes) : 1;
        BufferedImage normalized = applyExifOrientation(decoded, orientation);
        decoded = null;

        int width = normalized.getWidth();
        int height = normalized.getHeight();
        BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int bandTop = height;
        Graphics2D g = output.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawImage(normalized, 0, 0, null);

            int fontSize = Math.max(14, Math.min(30, width / 36));
            String family = resolveCjkFontFamily();
            String text = cjkText;
            if (family == null) {
                family = Font.SANS_SERIF;
                text = asciiText;
            } else {
                log.debug("watermark using CJK font family={}", family);
            }
            g.setFont(new Font(family, Font.BOLD, fontSize));
            FontMetrics fm = g.getFontMetrics();
            int padding = Math.max(8, fontSize / 2);
            int bandHeight = fm.getHeight() + padding * 2;
            bandTop = Math.max(0, height - bandHeight);
            g.setColor(new Color(0, 0, 0, 140));
            g.fillRect(0, bandTop, width, height - bandTop);
            g.setColor(Color.WHITE);
            String safeText = sanitize(text);
            int maxWidth = width - padding * 2;
            String drawn = safeText;
            while (fm.stringWidth(drawn) > maxWidth && drawn.length() > 8) {
                drawn = drawn.substring(0, drawn.length() - 2);
            }
            if (fm.stringWidth(drawn) > maxWidth) {
                g.setFont(new Font(family, Font.BOLD, Math.max(10, fontSize / 2)));
                fm = g.getFontMetrics();
                drawn = fm.stringWidth(safeText) > maxWidth
                        ? safeText.substring(0, Math.min(safeText.length(), 32)) : safeText;
            }
            int baseline = bandTop + padding + fm.getAscent();
            g.drawString(drawn, padding, baseline);
        } finally {
            g.dispose();
        }
        byte[] jpeg = encodeJpeg(output);
        if (jpeg == null || jpeg.length == 0) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "水印图片生成失败");
        }
        verifyWatermarked(normalized, output, bandTop);
        return jpeg;
    }

    /**
     * 先读取真实像素尺寸防解压炸弹（>60MP 拒绝），再通过 ImageReadParam 源降采样直接把最长边压到 <=2000px，
     * 避免全尺寸解码导致 OOM。
     */
    private BufferedImage decodeImage(byte[] bytes) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "无法解析图片内容");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "无法解析图片内容");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
                    throw new BizException(CommonErrorCode.BAD_REQUEST, "图片尺寸非法或过大");
                }
                int maxSide = Math.max(width, height);
                int step = maxSide > MAX_OUTPUT_SIDE
                        ? (int) Math.ceil(maxSide / (double) MAX_OUTPUT_SIDE) : 1;
                ImageReadParam param = reader.getDefaultReadParam();
                if (step > 1) {
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                BufferedImage img = reader.read(0, param);
                if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
                    throw new BizException(CommonErrorCode.BAD_REQUEST, "无法解析图片内容");
                }
                return img;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "无法解析图片内容");
        }
    }

    private byte[] encodeJpeg(BufferedImage image) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "缺少 JPEG 编码器");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(image, null, null), param);
            ios.flush();
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "水印图片编码失败");
        } finally {
            writer.dispose();
        }
    }

    /** 直接对比内存小图（原归一化图 vs 已绘制水印输出图），禁止再解码全尺寸输出字节 */
    private void verifyWatermarked(BufferedImage original, BufferedImage after, int bandTop) {
        if (after == null || after.getWidth() != original.getWidth() || after.getHeight() != original.getHeight()) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "水印图片尺寸校验失败");
        }
        int width = original.getWidth();
        int height = original.getHeight();
        int startY = Math.max(0, Math.min(bandTop, height - 1));
        int stepX = Math.max(1, width / 100);
        int stepY = Math.max(1, Math.max(1, height - startY) / 40);
        int total = 0;
        int changed = 0;
        for (int y = startY; y < height; y += stepY) {
            for (int x = 0; x < width; x += stepX) {
                total++;
                int a = original.getRGB(x, y);
                int b = after.getRGB(x, y);
                int diff = Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                        + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                        + Math.abs((a & 0xFF) - (b & 0xFF));
                if (diff > 25) {
                    changed++;
                }
            }
        }
        if (total == 0 || changed * 100 < total * 5) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "水印区域相对原图像素未发生有效变化");
        }
    }

    private static String sanitize(String text) {
        return text == null ? "" : text.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String resolveCjkFontFamily() {
        if (!cjkFamilyResolved) {
            synchronized (WatermarkService.class) {
                if (!cjkFamilyResolved) {
                    cachedCjkFamily = findCjkFontFamily();
                    cjkFamilyResolved = true;
                }
            }
        }
        return cachedCjkFamily;
    }

    private static String findCjkFontFamily() {
        try {
            String[] families = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            String[] preferred = {"Noto Sans CJK SC", "Noto Sans SC", "Source Han Sans SC", "WenQuanYi Micro Hei",
                    "WenQuanYi Zen Hei", "Microsoft YaHei", "SimHei", "SimSun", "PingFang SC", "Arial Unicode MS"};
            for (String want : preferred) {
                for (String family : families) {
                    if (family.equalsIgnoreCase(want)) {
                        Font f = new Font(family, Font.PLAIN, 16);
                        if (f.canDisplay('门') && f.canDisplay('店')) {
                            return family;
                        }
                    }
                }
            }
            for (String family : families) {
                Font f = new Font(family, Font.PLAIN, 16);
                if (f.canDisplay('门') && f.canDisplay('店')) {
                    return family;
                }
            }
        } catch (RuntimeException e) {
            log.warn("font detection failed, fallback to ASCII watermark");
        }
        return null;
    }

    private int readExifOrientation(byte[] bytes) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return 1;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                IIOMetadata metadata = reader.getImageMetadata(0);
                Node root = metadata.getAsTree("javax_imageio_jpeg_image_1.0");
                Node found = findNode(root, "Orientation");
                if (found instanceof IIOMetadataNode node) {
                    String value = node.getAttribute("value");
                    if (value != null && !value.isBlank()) {
                        return Integer.parseInt(value.trim());
                    }
                }
            } finally {
                reader.dispose();
            }
        } catch (RuntimeException | IOException e) {
            return 1;
        }
        return 1;
    }

    private static Node findNode(Node node, String name) {
        if (node == null) {
            return null;
        }
        if (name.equals(node.getNodeName())) {
            return node;
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node found = findNode(children.item(i), name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private BufferedImage applyExifOrientation(BufferedImage src, int orientation) {
        if (orientation <= 1 || orientation > 8) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        int targetW = swap ? h : w;
        int targetH = swap ? w : h;
        BufferedImage out = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            AffineTransform tx = new AffineTransform();
            switch (orientation) {
                case 2 -> { tx.translate(w, 0); tx.scale(-1, 1); }
                case 3 -> { tx.translate(w, h); tx.rotate(Math.PI); }
                case 4 -> { tx.translate(0, h); tx.scale(1, -1); }
                case 5 -> { tx.rotate(Math.PI / 2); tx.scale(1, -1); }
                case 6 -> { tx.translate(h, 0); tx.rotate(Math.PI / 2); }
                case 7 -> { tx.scale(-1, 1); tx.translate(-h, w); tx.rotate(-Math.PI / 2); }
                case 8 -> { tx.translate(0, w); tx.rotate(-Math.PI / 2); }
                default -> { }
            }
            g.drawImage(src, tx, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
