import type { PixelBox } from "@/shared/map";

/**
 * 지도 위 버튼이 차지하는 자리. 장소 이름이 버튼 밑에 깔리지 않게 합니다.
 * MyMapView(범례 · 핀 색상 · 내 위치)와 MapView(확대 · 축소)의 위치 클래스와 같은 값이라, 버튼을 옮기면 여기도 바꿉니다.
 */
export function mapControlBoxes({ width, height }: { width: number; height: number }): PixelBox[] {
  return [
    { left: 12, top: 12, right: 44, bottom: 44 }, // 범례: top-3 left-3 size-8
    { left: 12, top: height - 66, right: 44, bottom: height - 34 }, // 핀 색상 설정: bottom-8 left-3, 높이 9 안의 size-8
    { left: width - 52, top: height - 20, right: width - 4, bottom: height }, // 네이버 로고
    { left: width - 50, top: height - 107, right: width - 12, bottom: height - 32 }, // 확대 · 축소: right-3 bottom-8, size-9 두 개와 테두리
    { left: width - 48, top: height - 148, right: width - 12, bottom: height - 112 }, // 내 위치: right-3 bottom-28 size-9
  ];
}
