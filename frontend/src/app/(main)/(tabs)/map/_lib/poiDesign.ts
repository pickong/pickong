import { useSyncExternalStore } from "react";

/**
 * SYSTEM 장소 표시 디자인 비교. 개발 서버에서만 바꿀 수 있고, 운영 빌드는 늘 current입니다.
 * - current(A): 카테고리 색 원과 흰 배경 이름표
 * - compact(B): 작은 아이콘, 배경 없는 이름표, 겹침 방지
 * - sparse(C): compact에 줌별 간격(poiDensity.ts)을 더해 개수를 줄임
 * - balanced(D): sparse와 같고 줌 12~15의 간격만 좁혀 조금 더 채움
 * 디자인을 정하면 이 파일과 MapDesignSwitch를 지웁니다.
 */
export type PoiDesign = "current" | "compact" | "sparse" | "balanced";

const KEY = "pickong:dev-map-design";
const listeners = new Set<() => void>();

function read(): PoiDesign {
  const value = sessionStorage.getItem(KEY);
  return value === "compact" || value === "sparse" || value === "balanced" ? value : "current";
}

export function writePoiDesign(design: PoiDesign) {
  sessionStorage.setItem(KEY, design);
  listeners.forEach((l) => l());
}

const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => void listeners.delete(listener);
};

export const canSwitchPoiDesign = process.env.NODE_ENV !== "production";

export const usePoiDesign = (): PoiDesign =>
  useSyncExternalStore(subscribe, canSwitchPoiDesign ? read : () => "current", () => "current");
