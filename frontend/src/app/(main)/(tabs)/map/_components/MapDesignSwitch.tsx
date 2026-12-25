"use client";

import { cn } from "@/shared/lib/cn";
import { usePoiDesign, writePoiDesign, type PoiDesign } from "../_lib/poiDesign";

const DESIGNS: { value: PoiDesign; label: string }[] = [
  { value: "current", label: "A" },
  { value: "compact", label: "B" },
  { value: "sparse", label: "C" },
  { value: "balanced", label: "D1" },
  { value: "balanced-dark", label: "D2" },
  { value: "balanced-strong", label: "D3" },
];

/** 개발 서버에서만 보이는 SYSTEM 장소 디자인 전환 (poiDesign.ts). 같은 자리에서 바로 바꿔 비교합니다 */
export function MapDesignSwitch() {
  const design = usePoiDesign();
  return (
    <div role="group" aria-label="장소 표시 디자인 (개발용)" className="absolute top-3 right-3 z-10 flex overflow-hidden rounded-lg border border-line bg-white text-[12px] font-bold shadow-sm">
      {DESIGNS.map(({ value, label }) => (
        <button
          key={value}
          type="button"
          aria-pressed={design === value}
          onClick={() => writePoiDesign(value)}
          className={cn("size-8", design === value ? "bg-ink text-white" : "text-ink-sub")}
        >
          {label}
        </button>
      ))}
    </div>
  );
}
