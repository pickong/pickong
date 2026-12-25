"use client";

import { PlaceListItem, type SavedPlace } from "@/entities/place";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import type { SavedPinCluster } from "../_lib/savedPinClusters";

/**
 * 확대해도 나뉘지 않는 저장 장소 묶음(같은 건물 등)의 목록 (#437).
 * 장소 묶음 목록(PlaceClusterSheet)과 달리 저장 장소는 이미 모두 받아 왔으므로 다시 불러오지 않습니다.
 */
export function SavedClusterSheet({
  cluster,
  onClose,
  onSelect,
}: {
  /** null이면 닫힘 */
  cluster: SavedPinCluster | null;
  onClose: () => void;
  onSelect: (saved: SavedPlace) => void;
}) {
  return (
    <BottomSheet
      open={!!cluster}
      onClose={onClose}
      title={cluster ? `이 위치의 저장한 장소 ${cluster.count.toLocaleString("ko-KR")}곳` : undefined}
    >
      {cluster && (
        <div className="pb-[calc(8px+env(safe-area-inset-bottom))]">
          {cluster.members.map((saved) => (
            <PlaceListItem key={saved.id} place={saved.place} onClick={() => onSelect(saved)} />
          ))}
        </div>
      )}
    </BottomSheet>
  );
}
