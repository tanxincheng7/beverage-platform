package com.beverage.platform.sfa.support;

import java.math.BigDecimal;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.sfa.error.SfaErrorCode;

/**
 * 0 元商业地图方案：纯数学 Haversine 球面距离（地球半径 6371000m），仅在方法局部使用 double，返回整数米。
 */
public final class GeoDistanceUtils {

    private static final double EARTH_RADIUS_METERS = 6371000.0;

    private GeoDistanceUtils() {
    }

    public static void validateGcj02(BigDecimal lng, BigDecimal lat) {
        if (lng == null || lat == null) {
            throw new BizException(SfaErrorCode.COORDINATE_MISSING);
        }
        if (lng.compareTo(BigDecimal.valueOf(-180)) < 0 || lng.compareTo(BigDecimal.valueOf(180)) > 0
                || lat.compareTo(BigDecimal.valueOf(-90)) < 0 || lat.compareTo(BigDecimal.valueOf(90)) > 0) {
            throw new BizException(SfaErrorCode.COORDINATE_MISSING, "经纬度超出合法范围");
        }
    }

    public static int distanceMeters(BigDecimal lng1, BigDecimal lat1, BigDecimal lng2, BigDecimal lat2) {
        double lat1Rad = Math.toRadians(lat1.doubleValue());
        double lat2Rad = Math.toRadians(lat2.doubleValue());
        double deltaLat = Math.toRadians(lat2.doubleValue() - lat1.doubleValue());
        double deltaLng = Math.toRadians(lng2.doubleValue() - lng1.doubleValue());
        double a = Math.sin(deltaLat / 2) * Math.sin(deltaLat / 2)
                + Math.cos(lat1Rad) * Math.cos(lat2Rad) * Math.sin(deltaLng / 2) * Math.sin(deltaLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return (int) Math.round(EARTH_RADIUS_METERS * c);
    }
}
