import type { LucideIcon } from "lucide-react";
import type { LatLng, LatLngBounds } from "@/shared/lib/geo";

export type { LatLng, LatLngBounds };

/**
 * primary: 강조 핀 · muted: 흐린 핀 · fixed: 고정(진한) 핀 · poi: 지도 위 일반 장소(작은 점) · cluster: 장소 묶음(숫자 원)
 * · place: 종류별 색과 아이콘이 있는 작은 원 (appearance 필요)
 * · symbol: 배경 지도에 섞이는 작은 아이콘. 원 · 그림자 없이 아이콘과 이름에 appearance 색을 칠합니다 (appearance 필요)
 */
export type MarkerTone = "primary" | "muted" | "fixed" | "poi" | "cluster" | "place" | "symbol";

/** symbol 마커의 이름표 위치 (아이콘 기준) */
export type MarkerTitleSide = "right" | "left" | "top" | "bottom";

/**
 * symbol 마커 이름표의 글자 모양. 크기 · 굵기 · 외곽선은 naver/markerSize.ts의 SYMBOL_TITLE
 * regular: 11px 500 · strong: 12px 600과 조금 넓고 부드러운 흰 외곽선
 */
export type SymbolTitleStyle = "regular" | "strong";

/** place 마커의 모습. 화면이 정하고, 지도는 그대로 그립니다. */
export interface MarkerAppearance {
  /**
   * 원 배경 색 토큰 (globals.css의 CSS 변수 이름, 예: "--color-pin-cafe").
   * 지도 SDK 스타일에 덮이지 않도록 클래스가 아니라 인라인 스타일로 칠합니다.
   */
  colorToken: string;
  /** symbol 이름표의 글자 색 토큰. 없으면 colorToken */
  titleColorToken?: string;
  /** 원 안의 흰 아이콘 */
  icon: LucideIcon;
  /** 모양. 기본은 원(circle). square는 둥근 사각형 (예: 여러 장소가 있는 건물) */
  shape?: "circle" | "square";
}

export interface MapMarker {
  id: string;
  position: LatLng;
  /** 핀 안에 표시할 짧은 글자 (번호 · 묶음 개수 등) */
  label?: string;
  /** 핀 아래 작은 이름표 */
  title?: string;
  /** 강조 핀이 아니어도 이름표를 늘 보여 줍니다 (기본은 선택했을 때만) */
  alwaysShowTitle?: boolean;
  /** tone이 symbol일 때 이름표를 둘 자리. 없으면 아이콘만 그립니다 */
  titleSide?: MarkerTitleSide;
  /** tone이 symbol일 때 이름표의 글자 모양. 기본은 regular */
  titleStyle?: SymbolTitleStyle;
  /** 고르지 않았어도 다른 마커보다 위에 그립니다 (예: 검색에서 고른 장소) */
  onTop?: boolean;
  tone?: MarkerTone;
  /** tone이 place · symbol일 때의 색 · 아이콘 */
  appearance?: MarkerAppearance;
  /** 핀(primary · muted)과 묶음(cluster)의 색. 없으면 tone의 기본 색 */
  pinColor?: MarkerPinColor;
  /** 핀(primary · muted · fixed) 안의 아이콘. 핀 글자 색으로 그리고, label이 있으면 label을 씁니다 */
  icon?: LucideIcon;
}

/** 핀 배경과 핀 위 글자의 색 토큰 (globals.css의 CSS 변수 이름) */
export interface MarkerPinColor {
  colorToken: string;
  textColorToken: string;
}
