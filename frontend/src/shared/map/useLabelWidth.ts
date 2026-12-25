"use client";

import { useMemo, useSyncExternalStore } from "react";
import { SYMBOL_TITLE, type LabelWidth } from "./naver/markerSize";

let fontVersion = 0;

/** 글꼴 파일이 새로 도착할 때마다 알립니다. 한글 글꼴은 쓰는 글자에 따라 나눠 내려받아 여러 번 올 수 있습니다. */
function subscribeFonts(onChange: () => void) {
  const fonts = document.fonts;
  const changed = () => {
    fontVersion++;
    onChange();
  };
  fonts?.addEventListener("loadingdone", changed);
  return () => fonts?.removeEventListener("loadingdone", changed);
}

function createLabelWidth(): LabelWidth {
  const context = document.createElement("canvas").getContext("2d");
  const family = getComputedStyle(document.body).fontFamily;
  const labelFamily = getComputedStyle(document.documentElement).getPropertyValue("--font-map-label").trim();
  const widths = new Map<string, number>();
  return (text, kind) => {
    const key = `${kind}:${text}`;
    let width = widths.get(key);
    if (width === undefined) {
      // 마커 이름표를 그리는 스타일(NaverMapView의 symbolElement · titleEl)과 같은 글꼴입니다. title은 좌우 여백 4px 포함
      const [weight, size, padding] = kind === "title" ? [700, 10, 8] : [SYMBOL_TITLE[kind].weight, SYMBOL_TITLE[kind].fontSize, 0];
      if (context) context.font = `${weight} ${size}px ${kind === "strong" && labelFamily ? `${labelFamily}, ` : ""}${family}`;
      width = Math.ceil(context ? context.measureText(text).width : text.length * size) + padding;
      widths.set(key, width);
    }
    return width;
  };
}

/** 지도 이름표의 글자 폭을 실제 글꼴로 잽니다. 글꼴이 바뀌면 새 함수를 돌려주므로 다시 계산하면 됩니다. 서버에서는 null */
export function useLabelWidth(): LabelWidth | null {
  const version = useSyncExternalStore(subscribeFonts, () => fontVersion, () => -1);
  return useMemo(() => (version < 0 ? null : createLabelWidth()), [version]);
}
