import { SYMBOL_TOUCH_SIZE } from "@/shared/map";

/**
 * 줌마다 SYSTEM 아이콘끼리 띄우는 거리(px). 화면이 넓으면 그만큼 더 그리고, 한 지역에 몰리지 않습니다.
 * 한 단계 확대하면 화면에서 거리가 두 배가 되므로, 다음 줌의 값이 두 배보다 작으면 보이던 장소가 간격 때문에 빠지지 않습니다.
 * 저장 · 게시물 장소는 이 간격과 관계없이 모두 그립니다.
 */
const SPACING = {
  /** C: 가장 한산함 */
  sparse: { 12: 108, 13: 110, 14: 88, 15: 86, 16: 66, 17: 48 },
  /** D: B와 C 사이. 비어 보이던 줌 12~15만 좁히고, 네이버 지도의 상점 표시가 많아지는 16부터는 C와 같습니다 */
  balanced: { 12: 96, 13: 80, 14: 72, 15: 76, 16: 66, 17: 48 },
} satisfies Record<string, Record<number, number>>;

/** gridZoom은 mapGridZoom으로 맞춘 정수 줌. 18 이상은 누르는 영역만 겹치지 않으면 모두 그립니다 */
export const poiSpacing = (density: keyof typeof SPACING, gridZoom: number): number =>
  (SPACING[density] as Record<number, number>)[Math.max(12, gridZoom)] ?? SYMBOL_TOUCH_SIZE;
