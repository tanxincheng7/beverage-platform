package com.beverage.platform.common.storage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.ObjectStorageSpi;

/**
 * 后台安全文件预览/下载：严格白名单对象前缀 + 扩展名，读取仍走 ObjectStorageSpi（复用 LocalDiskObjectStorageImpl 路径穿越防护）。
 * 仅允许业务对象前缀（SFA 拜访照片 sfa/visits/、发票 PDF invoice/ 以及业务上传前缀 store/payment/return/delivery），
 * 扩展名仅允许 .jpg/.jpeg/.png/.webp/.pdf；其余一律 400 拒绝，禁止读取配置/脚本等敏感文件。
 */
@Service
public class SecureFilePreviewService {

    private static final int MAX_KEY_LENGTH = 255;

    /** 前缀 → 允许读取该前缀对象的角色矩阵（最小权限，按业务域收窄） */
    private static final Map<String, Set<RoleCode>> PREFIX_ROLES = buildPrefixRoles();

    private static Map<String, Set<RoleCode>> buildPrefixRoles() {
        Map<String, Set<RoleCode>> map = new LinkedHashMap<>();
        map.put("sfa/visits/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.SALES_MANAGER));
        map.put("invoice/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.FINANCE));
        map.put("payment/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.FINANCE));
        map.put("store/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.SALES_MANAGER, RoleCode.FINANCE));
        map.put("return/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.WAREHOUSE, RoleCode.FINANCE));
        map.put("delivery/", Set.of(RoleCode.SUPER_ADMIN, RoleCode.ADMIN, RoleCode.WAREHOUSE, RoleCode.FINANCE));
        return Map.copyOf(map);
    }

    private static final List<String> ALLOWED_PREFIXES = List.copyOf(PREFIX_ROLES.keySet());

    private static final Map<String, String> EXTENSION_CONTENT_TYPES = Map.of(
            ".jpg", "image/jpeg",
            ".jpeg", "image/jpeg",
            ".png", "image/png",
            ".webp", "image/webp",
            ".pdf", "application/pdf");

    /** 仅图片 inline 预览，PDF 及其他一律 attachment，避免浏览器直接渲染不可信内容 */
    private static final Set<String> INLINE_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp");

    /** 只允许字母/数字开头，后续仅允许 ASCII 字母、数字、/、_、.、-（天然拒绝反斜杠、冒号、百分号、空白、引号与控制字符） */
    private static final Pattern SAFE_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9/_.-]*$");

    private final ObjectStorageSpi objectStorage;

    public SecureFilePreviewService(ObjectStorageSpi objectStorage) {
        this.objectStorage = objectStorage;
    }

    public PreviewFile load(String rawKey) {
        return loadByValidatedKey(validateKey(rawKey));
    }

    /** 校验并返回规范化 key（供 Controller 先做前缀角色鉴权） */
    public String validateKeyForPreview(String rawKey) {
        return validateKey(rawKey);
    }

    /** 按对象 key 前缀返回允许读取的角色集合（最小权限矩阵） */
    public Set<RoleCode> requiredRolesForKey(String validatedKey) {
        for (Map.Entry<String, Set<RoleCode>> entry : PREFIX_ROLES.entrySet()) {
            if (validatedKey.startsWith(entry.getKey())) {
                return entry.getValue();
            }
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, "不支持的对象路径");
    }

    /** 读取已通过 {@link #validateKeyForPreview(String)} 校验的 key */
    public PreviewFile loadByValidatedKey(String validatedKey) {
        String filename = validatedKey.substring(validatedKey.lastIndexOf('/') + 1);
        String extension = extensionOf(filename);
        boolean inline = INLINE_EXTENSIONS.contains(extension);
        byte[] content = objectStorage.getObject(validatedKey);
        return new PreviewFile(content, EXTENSION_CONTENT_TYPES.get(extension), filename, inline);
    }

    String validateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "对象 key 不能为空");
        }
        if (rawKey.length() > MAX_KEY_LENGTH || !rawKey.equals(rawKey.trim())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
        }
        if (!SAFE_KEY_PATTERN.matcher(rawKey).matches() || rawKey.contains("..")) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
        }
        String[] segments = rawKey.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
            }
        }
        boolean allowedPrefix = ALLOWED_PREFIXES.stream()
                .anyMatch(prefix -> rawKey.startsWith(prefix) && rawKey.length() > prefix.length());
        if (!allowedPrefix) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "不支持的对象路径");
        }
        String filename = segments[segments.length - 1];
        String extension = extensionOf(filename);
        if (!EXTENSION_CONTENT_TYPES.containsKey(extension)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "不支持的文件类型");
        }
        return rawKey;
    }

    private static String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot <= 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot).toLowerCase(Locale.ROOT);
    }

    public record PreviewFile(byte[] content, String contentType, String filename, boolean inline) {
    }
}
