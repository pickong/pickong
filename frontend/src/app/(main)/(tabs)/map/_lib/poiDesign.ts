import { useSyncExternalStore } from "react";
import type { SymbolTitleStyle } from "@/shared/map";

/**
 * SYSTEM 장소 표시 디자인 비교. 개발 서버에서만 바꿀 수 있고, 운영 빌드는 늘 current입니다.
 * - current(A): 카테고리 색 원과 흰 배경 이름표
 * - compact(B): 작은 아이콘, 배경 없는 이름표, 겹침 방지
 * - sparse(C): compact에 줌별 간격(poiDensity.ts)을 더해 개수를 줄임
 * - balanced(D): sparse와 같고 줌 12~15의 간격만 좁혀 조금 더 채움
 * - balanced-dark(D-2): balanced에서 이름 글자만 한 톤 진하게
 * - balanced-strong(D-3): D-2에서 이름 글자를 12px 600으로 키우고 흰 외곽선을 조금 넓게
 * 디자인을 정하면 이 파일과 MapDesignSwitch를 지웁니다.
 */
const DESIGNS = ["current", "compact", "sparse", "balanced", "balanced-dark", "balanced-strong"] as const;
export type PoiDesign = (typeof DESIGNS)[number];

/** 이름표 글자를 아이콘보다 진한 색으로 칠하는지와 글자 모양 */
export const poiTitle = (design: PoiDesign): { dark: boolean; style: SymbolTitleStyle } => ({
  dark: design === "balanced-dark" || design === "balanced-strong",
  style: design === "balanced-strong" ? "strong" : "regular",
});

const KEY = "pickong:dev-map-design";
const listeners = new Set<() => void>();

function read(): PoiDesign {
  const value = sessionStorage.getItem(KEY);
  return DESIGNS.find((design) => design === value) ?? "current";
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
