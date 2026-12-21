"use client";

import { MapPin, Search } from "lucide-react";
import { useState } from "react";
import { addressSearchKeyword, useAddressSearch, useLocateAddress, type AddressMatch } from "@/entities/place";
import { errorMessage } from "@/shared/api/errors";
import { useDebounced } from "@/shared/lib/useDebounced";
import type { LatLng } from "@/shared/map";
import { Button } from "@/shared/ui/Button";
import { Notice, Spinner } from "@/shared/ui/display";
import { Input } from "@/shared/ui/form";

type AddressSearchPanelProps = {
  /** 고른 주소의 위치(건물 기준)를 받았을 때 */
  onLocate: (location: LatLng, address: AddressMatch) => void;
  onClose: () => void;
};

/**
 * 주소로 위치 찾기 (#629). 도로명 · 지번 주소나 건물 이름으로 찾고, 고른 주소의 위치를 받아 넘깁니다.
 * 위치는 건물 기준이라 부르는 쪽은 지도를 옮기기만 하고 사용자가 핀을 맞춥니다.
 */
export function AddressSearchPanel({ onLocate, onClose }: AddressSearchPanelProps) {
  const [query, setQuery] = useState("");
  const debounced = useDebounced(query);
  const keyword = addressSearchKeyword(debounced);
  const search = useAddressSearch(debounced);
  const locate = useLocateAddress();
  const [pickingId, setPickingId] = useState<string | null>(null);

  const pick = (address: AddressMatch) => {
    setPickingId(address.id);
    locate.mutate(address.id, {
      onSuccess: (location) => onLocate(location, address),
      onSettled: () => setPickingId(null),
    });
  };

  const result = keyword ? search.data : undefined;
  /** 검색어를 바꾸거나 지운 직후 아직 이전 검색어의 결과가 보이는 동안. 이때는 고를 수 없게 합니다 */
  const typing = query !== debounced;

  return (
    <div>
      <div className="relative">
        <Search size={18} className="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-ink-faint" />
        <Input
          type="search"
          autoFocus
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="도로명, 지번, 건물 이름 (예: 왕십리로 83)"
          aria-label="주소 검색"
          maxLength={80}
          className="pl-10"
        />
        {keyword && search.isFetching && <Spinner className="absolute top-1/2 right-3.5 size-4 -translate-y-1/2" />}
      </div>

      <div className="mt-3 max-h-[46dvh] min-h-40 overflow-y-auto overscroll-contain">
        {!keyword && <p className="py-6 text-center text-[13px] text-ink-sub">주소나 건물 이름을 두 글자 이상 입력해 주세요.</p>}
        {keyword && search.isError && <Notice tone="danger">{errorMessage(search.error)}</Notice>}
        {result && result.addresses.length === 0 && (
          <p className="py-6 text-center text-[13px] text-ink-sub">
            찾는 주소가 없어요. 가게 이름 대신 도로명이나 건물 이름으로 찾아 주세요.
          </p>
        )}
        {result && result.addresses.length > 0 && (
          <ul>
            {result.addresses.map((address) => (
              <li key={`${address.id}:${address.roadAddress}`}>
                <button
                  type="button"
                  onClick={() => pick(address)}
                  disabled={locate.isPending || typing}
                  className="flex w-full items-start gap-3 border-b border-line py-3 text-left active:bg-fill disabled:opacity-60"
                >
                  <MapPin size={18} className="mt-0.5 shrink-0 text-ink-faint" />
                  <span className="min-w-0 flex-1">
                    <span className="block text-[14px] font-bold">{address.buildingName ?? address.roadAddress}</span>
                    {address.buildingName && <span className="block text-[13px] text-ink">{address.roadAddress}</span>}
                    <span className="block text-[12px] text-ink-sub">지번 {address.jibunAddress}</span>
                  </span>
                  {pickingId === address.id && <Spinner className="mt-1 size-4 shrink-0" />}
                </button>
              </li>
            ))}
          </ul>
        )}
        {result && result.totalCount > result.addresses.length && (
          <p className="pt-3 text-center text-[12px] text-ink-sub">
            결과가 {result.totalCount.toLocaleString()}건 있어요. 동 이름이나 번지를 더 넣으면 정확해져요.
          </p>
        )}
      </div>

      {locate.isError && (
        <Notice tone="danger" className="mt-3">
          {errorMessage(locate.error)}
        </Notice>
      )}
      <Button variant="outline" block className="mt-4" onClick={onClose}>
        지도에서 직접 맞추기
      </Button>
    </div>
  );
}
