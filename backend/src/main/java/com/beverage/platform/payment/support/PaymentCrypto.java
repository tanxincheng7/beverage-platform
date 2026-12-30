package com.beverage.platform.payment.support;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.error.PaymentErrorCode;

/**
 * 支付协议密码学工具（JDK 内置实现，不依赖任何支付 SDK）：
 * RSA2（SHA256withRSA）加签/验签、AES-256-GCM 解密（APIv3Key 32 字节、nonce 12 字节 ASCII 原文、AAD）。
 */
public final class PaymentCrypto {

    private static final String SIGN_ALGORITHM = "SHA256withRSA";
    private static final int API_V3_KEY_BYTES = 32;
    private static final int GCM_NONCE_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final char[] NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private PaymentCrypto() {
    }

    public static String rsaSign(String content, PrivateKey privateKey) {
        try {
            Signature signature = Signature.getInstance(SIGN_ALGORITHM);
            signature.initSign(privateKey);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (Exception e) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付渠道签名失败");
        }
    }

    public static boolean rsaVerify(String content, String signatureBase64, PublicKey publicKey) {
        if (signatureBase64 == null || signatureBase64.isBlank()) {
            return false;
        }
        try {
            Signature signature = Signature.getInstance(SIGN_ALGORITHM);
            signature.initVerify(publicKey);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(signatureBase64.trim()));
        } catch (Exception e) {
            return false;
        }
    }

    /** 解析 RSA 私钥：支持 PEM（PKCS#8）或单行 Base64（PKCS#8 DER） */
    public static PrivateKey parseRsaPrivateKey(String text) {
        try {
            byte[] der = Base64.getDecoder().decode(stripPem(text));
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "商户 RSA 私钥配置不合法");
        }
    }

    /** 解析 RSA 公钥：支持 X.509 公钥 PEM/Base64，或 X.509 证书 PEM */
    public static PublicKey parseRsaPublicKey(String text) {
        try {
            if (text != null && text.contains("BEGIN CERTIFICATE")) {
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                X509Certificate cert = (X509Certificate) cf.generateCertificate(
                        new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
                return cert.getPublicKey();
            }
            byte[] der = Base64.getDecoder().decode(stripPem(text));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "平台 RSA 公钥配置不合法");
        }
    }

    private static String stripPem(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("empty key material");
        }
        return text.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
    }

    /**
     * AES-256-GCM 解密：
     * - key 为 32 字节 APIv3Key（UTF-8 原文字节）；
     * - nonce 为 12 字节 ASCII 原文（严禁 Base64 解码）；
     * - associatedData 作为 AAD（为空串/ null 时等价无 AAD，如 /v3/certificates）。
     */
    public static String aesGcmDecrypt(String apiV3Key, String nonce, String associatedData, String ciphertextBase64) {
        try {
            byte[] keyBytes = apiV3Key == null ? new byte[0] : apiV3Key.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length != API_V3_KEY_BYTES) {
                throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "APIv3Key 必须为 32 字节");
            }
            byte[] nonceBytes = nonce == null ? new byte[0] : nonce.getBytes(StandardCharsets.UTF_8);
            if (nonceBytes.length != GCM_NONCE_BYTES) {
                throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调 nonce 必须为 12 字节");
            }
            byte[] aad = associatedData == null ? new byte[0] : associatedData.getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, nonceBytes));
            if (aad.length > 0) {
                cipher.updateAAD(aad);
            }
            byte[] plain = cipher.doFinal(Base64.getDecoder().decode(ciphertextBase64));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调解密失败");
        }
    }

    public static String randomNonce(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(NONCE_CHARS[RANDOM.nextInt(NONCE_CHARS.length)]);
        }
        return sb.toString();
    }
}
