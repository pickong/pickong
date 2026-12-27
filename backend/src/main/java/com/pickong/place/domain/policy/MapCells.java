package com.pickong.place.domain.policy;

/**
 * 조회 범위에 조금이라도 걸치는 격자 칸 전체. 칸 번호는 minX~maxX, minY~maxY(양 끝 포함)입니다.
 *
 * <p>범위로 자른 장소만 세면 화면 가장자리 칸은 일부만 세어져, 지도를 옮길 때마다 개수와 위치가 바뀝니다.
 * 칸 전체를 세면 어디서 보든 같은 칸은 같은 묶음이 됩니다. 대신 한 변이 최대 두 칸까지 넓어집니다.
 *
 * @param cellSize 한 칸의 크기(메르카토르 투영, 도 단위)
 */
public record MapCells(double cellSize, long minX, long maxX, long minY, long maxY) {

    /** 칸 경계를 위도로 되돌릴 때의 오차보다 큰 여유(도, 약 0.1mm). 넘치게 읽은 장소는 칸 번호로 다시 거릅니다. */
    private static final double MARGIN = 1e-9;

    /** 경도 west~east, 위도 south~north에 걸치는 칸 */
    public static MapCells covering(double west, double south, double east, double north, double cellSize) {
        return new MapCells(
                cellSize,
                index(west, cellSize),
                index(east, cellSize),
                index(MapGridPolicy.mercatorLatitude(south), cellSize),
                index(MapGridPolicy.mercatorLatitude(north), cellSize));
    }

    private static long index(double value, double cellSize) {
        return (long) Math.floor(value / cellSize);
    }

    public double west() {
        return minX * cellSize - MARGIN;
    }

    public double east() {
        return (maxX + 1) * cellSize + MARGIN;
    }

    public double south() {
        return MapGridPolicy.latitude(minY * cellSize) - MARGIN;
    }

    public double north() {
        return MapGridPolicy.latitude((maxY + 1) * cellSize) + MARGIN;
    }

    /**
     * 세로 칸 경계의 위도. 남쪽부터 minY번 칸의 아래, …, maxY번 칸의 위까지 (칸 수 + 1)개입니다.
     * 장소마다 투영을 계산하지 않고 이 값과 비교해 칸 번호를 구할 때 씁니다.
     */
    public double[] rowEdgeLatitudes() {
        double[] edges = new double[Math.toIntExact(maxY - minY + 2)];
        for (int i = 0; i < edges.length; i++) {
            edges[i] = MapGridPolicy.latitude((minY + i) * cellSize);
        }
        return edges;
    }
}
