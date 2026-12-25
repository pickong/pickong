package com.pickong.place.domain.policy;

/**
 * 지도 장소를 묶는 격자 크기. 화면에서 정사각형이 되도록 메르카토르 투영(도 단위)으로 계산합니다.
 * 크기를 2의 거듭제곱으로 맞춰, 같은 축척에서 지도를 옮겨도 묶음이 바뀌지 않습니다.
 *
 * <p>화면의 줌을 알면 줌으로 정합니다(cellSizeAtZoom). 범위로 정하면(cellSize) 같은 줌이라도 위도에 따라 달라지는
 * 소수점 처리 때문에 범위가 조금 커진 순간 칸이 두 배가 되어, 지도를 옮길 때 묶음이 통째로 바뀔 수 있습니다.
 */
public final class MapGridPolicy {

    /** 긴 변을 나누는 최대 칸 수. 2의 거듭제곱으로 올리므로 실제로는 이 값의 절반 ~ 이 값입니다. */
    static final int MAX_CELLS_PER_SIDE = 10;

    /** 줌으로 정할 때 받는 줌 범위. SYSTEM 장소는 줌 12부터 그리고, 네이버 지도의 최대 줌은 21입니다. */
    public static final int MIN_ZOOM = 11;
    public static final int MAX_ZOOM = 21;

    /** 줌 0에서 한 칸의 크기는 2^6도. 512px 타일(360도) 기준으로 정수 줌에서 한 칸이 약 91px입니다. */
    private static final int CELL_EXPONENT_AT_ZOOM_0 = 6;

    /** 줌으로 정할 때 긴 변의 최대 칸 수. 화면보다 훨씬 넓은 범위를 큰 줌으로 불러 묶음이 수만 개가 되는 것을 막습니다. */
    static final int MAX_CELLS_PER_SIDE_AT_ZOOM = 64;

    /** 메르카토르 투영은 극에서 무한대가 되므로 지도에서 쓰는 한계로 자릅니다. */
    private static final double MAX_LATITUDE = 85.05;

    private MapGridPolicy() {
    }

    /** 범위에 맞는 격자 한 칸의 크기. 항상 0보다 큽니다. */
    public static double cellSize(double west, double south, double east, double north) {
        double cell = Math.max(longSide(west, south, east, north) / MAX_CELLS_PER_SIDE, Double.MIN_NORMAL);
        return Math.scalb(1.0, (int) Math.ceil(Math.log(cell) / Math.log(2)));
    }

    /** 줌에 맞는 격자 한 칸의 크기. 범위와 관계없이 같은 줌이면 늘 같습니다. */
    public static double cellSizeAtZoom(int zoom) {
        return Math.scalb(1.0, CELL_EXPONENT_AT_ZOOM_0 - zoom);
    }

    /** 이 범위를 줌 기준 격자로 묶어도 되는지. 칸이 너무 많아지면 false이고, 그때는 범위로 크기를 정합니다. */
    public static boolean fitsZoom(double west, double south, double east, double north, int zoom) {
        return longSide(west, south, east, north) <= cellSizeAtZoom(zoom) * MAX_CELLS_PER_SIDE_AT_ZOOM;
    }

    private static double longSide(double west, double south, double east, double north) {
        return Math.max(east - west, mercatorLatitude(north) - mercatorLatitude(south));
    }

    static double mercatorLatitude(double latitude) {
        double clamped = Math.clamp(latitude, -MAX_LATITUDE, MAX_LATITUDE);
        return Math.toDegrees(Math.log(Math.tan(Math.toRadians(45 + clamped / 2))));
    }

    /** mercatorLatitude의 역함수 */
    static double latitude(double mercatorLatitude) {
        return 2 * Math.toDegrees(Math.atan(Math.exp(Math.toRadians(mercatorLatitude)))) - 90;
    }
}
