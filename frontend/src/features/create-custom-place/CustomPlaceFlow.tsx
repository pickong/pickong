"use client";

import { Crosshair, Search } from "lucide-react";
import { useState, type ReactNode } from "react";
import { CATEGORY_LABEL, FILTER_CATEGORIES, useCreateCustomPlace, type AddressMatch, type Place, type PlaceCategory } from "@/entities/place";
import { errorMessage } from "@/shared/api/errors";
import { MapView, type LatLng } from "@/shared/map";
import { Button } from "@/shared/ui/Button";
import { Chip } from "@/shared/ui/controls";
import { Notice } from "@/shared/ui/display";
import { Field, Input, Textarea } from "@/shared/ui/form";
import { AddressSearchPanel } from "./AddressSearchPanel";

const DEFAULT_CENTER: LatLng = { lat: 37.5446, lng: 127.0525 };

type CustomPlaceFlowProps = {
  initialName?: string;
  submitLabel?: string;
  /** 입력 단계 하단에 추가로 보여줄 내용 (예: 컬렉션 선택) */
  extra?: ReactNode;
  /** 바깥에서 이미 위치를 골랐으면 지도 단계를 건너뛰고 바로 입력 단계로 */
  location?: LatLng;
  /** 위치를 바깥에서 고른 경우 ‘좌표 다시 선택’을 눌렀을 때 */
  onRepick?: () => void;
  /** 설명 칸을 숨김. 게시물 작성처럼 글을 이미 따로 받는 곳에서 씀 (#308) */
  hideDetails?: boolean;
  onCreated: (place: Place) => void | Promise<void>;
};

/** 지도에서 좌표를 확정하고 내 장소를 만들어 내 지도에 저장합니다 (#312). */
export function CustomPlaceFlow({
  initialName = "",
  submitLabel,
  extra,
  location,
  onRepick,
  hideDetails = false,
  onCreated
}: CustomPlaceFlowProps) {
  const [step, setStep] = useState<"pick" | "form">(location ? "form" : "pick");
  const [center, setCenter] = useState<LatLng>(location ?? DEFAULT_CENTER);
  const [confirmed, setConfirmed] = useState<LatLng | null>(location ?? null);
  // 주소로 위치 찾기 (#629): 검색 패널을 열었는지, 마지막으로 찾은 주소(안내 문구용).
  // 검색 패널을 여는 동안 지도는 내려가고, 닫으면 center(찾은 위치 또는 마지막으로 맞춘 위치)에서 다시 그립니다.
  // 그래서 결과를 고르지 않고 닫아도 핀이 그대로이고, 화면의 핀과 '이 위치로 지정'의 좌표가 같습니다.
  const [searching, setSearching] = useState(false);
  const [found, setFound] = useState<AddressMatch | null>(null);

  if (step === "pick" || !confirmed) {
    if (searching) {
      return (
        <div>
          <h2 className="text-[18px] font-bold">주소로 찾기</h2>
          <p className="mt-1 mb-4 text-[13px] text-ink-sub">고른 주소로 지도를 옮겨요. 핀은 그다음에 맞춰 주세요.</p>
          <AddressSearchPanel
            onLocate={(point, address) => {
              setFound(address);
              setCenter(point);
              setSearching(false);
            }}
            onClose={() => setSearching(false)}
          />
        </div>
      );
    }
    return (
      <div>
        <div className="flex items-start justify-between gap-3">
          <h2 className="text-[18px] font-bold">지도를 움직여 위치를 맞춰 주세요</h2>
          <Button variant="secondary" size="sm" icon={<Search size={15} />} className="shrink-0" onClick={() => setSearching(true)}>
            주소로 찾기
          </Button>
        </div>
        <p className="mt-1 text-[13px] text-ink-sub">
          {found
            ? `‘${found.buildingName ?? found.roadAddress}’ 근처로 옮겼어요. 가운데 핀을 정확한 곳에 맞춰 주세요.`
            : "가운데 핀이 가리키는 곳으로 저장돼요."}
        </p>
        <MapView
          className="-mx-5 mt-4 h-[46dvh] min-h-72"
          // 지도는 처음 중심만 읽으므로, 움직일 때마다 바뀌는 center를 넘겨도 다시 그릴 때만 쓰입니다
          center={center}
          metersPerPixel={2.4}
          crosshair
          onCenterChange={setCenter}
          caption="예시 지도 · 좌표 지정"
        />
        <div className="mt-4 flex items-center gap-2 rounded-card bg-soft px-4 py-3 text-[13px]">
          <Crosshair size={16} className="text-primary-deep" />
          <span className="font-bold">선택한 좌표</span>
          <span className="text-ink-sub tabular-nums">
            {center.lat.toFixed(5)}, {center.lng.toFixed(5)}
          </span>
        </div>
        <Button
          block
          className="mt-4"
          onClick={() => {
            setConfirmed(center);
            // 좌표를 다시 고르러 오면 확정한 위치(center)에서 시작하므로 찾은 주소 안내는 지웁니다
            setFound(null);
            setStep("form");
          }}
        >
          이 위치로 지정
        </Button>
      </div>
    );
  }

  return (
    <DetailsForm
      location={confirmed}
      onRepick={onRepick ?? (() => setStep("pick"))}
      initialName={initialName}
      submitLabel={submitLabel ?? "내 지도에 저장"}
      extra={extra}
      hideDetails={hideDetails}
      onCreated={onCreated}
    />
  );
}

function DetailsForm({
  location,
  onRepick,
  initialName,
  submitLabel,
  extra,
  hideDetails,
  onCreated
}: {
  location: LatLng;
  onRepick: () => void;
  initialName: string;
  submitLabel: string;
  extra?: ReactNode;
  hideDetails: boolean;
  onCreated: (place: Place) => void | Promise<void>;
}) {
  const create = useCreateCustomPlace();
  const [name, setName] = useState(initialName);
  const [description, setDescription] = useState("");
  const [category, setCategory] = useState<PlaceCategory>("ETC");
  const [finishing, setFinishing] = useState(false);

  const submit = () => {
    // 내 장소는 공개 범위 · 사진 주소를 보내지 않습니다 (항상 비공개, 사진은 만든 뒤 저장 장소 사진으로)
    create.mutate(
      { name: name.trim(), lat: location.lat, lng: location.lng, description, category },
      {
        onSuccess: async (place) => {
          setFinishing(true);
          try {
            await onCreated(place);
          } finally {
            setFinishing(false);
          }
        },
      },
    );
  };

  return (
    <div className="space-y-6">
      <Field label="장소 이름" htmlFor="cp-name">
        <Input id="cp-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="예: 노을이 예쁜 서울숲 벤치" maxLength={40} autoFocus />
      </Field>
      <Field label="선택 위치">
        <div className="flex items-center justify-between rounded-control bg-soft px-4 py-3 text-[13px]">
          <span className="tabular-nums text-ink-sub">
            {location.lat.toFixed(5)}, {location.lng.toFixed(5)}
          </span>
          <button type="button" onClick={onRepick} className="font-bold text-primary-deep">
            좌표 다시 선택 →
          </button>
        </div>
      </Field>
      {/* 설명은 장소 자체의 소개. 게시물 작성에서는 숨김(글을 따로 받음, #308). 사진 칸은 제보 모드에만 있음(#313) */}
      {!hideDetails && (
        <Field label="설명" htmlFor="cp-desc" optional>
          <Textarea id="cp-desc" value={description} onChange={(e) => setDescription(e.target.value)} placeholder="나무 사이로 햇살이 들어오는 자리" className="min-h-20" maxLength={200} />
        </Field>
      )}
      <Field label="카테고리">
        <div className="flex flex-wrap gap-1.5">
          {[...FILTER_CATEGORIES, "ETC" as const].map((c) => (
            <Chip key={c} selected={category === c} onClick={() => setCategory(c)}>
              {CATEGORY_LABEL[c]}
            </Chip>
          ))}
        </div>
      </Field>
      {/* 장소 직접 추가 · 게시물 장소 연결 · 링크 가져오기가 함께 쓰는 입력이라, 만든 장소가 어떻게 되는지 여기서 알려 줍니다 (#312) */}
      <p className="text-[13px] leading-relaxed text-ink-sub">
        만든 장소는 내 지도에 저장되고 나만 볼 수 있어요. 게시물에 올리면 그 게시물을 볼 수 있는 사람에게 보여요.
      </p>
      {extra}
      {create.isError && <Notice tone="danger">{errorMessage(create.error)}</Notice>}
      <Button block onClick={submit} disabled={!name.trim()} loading={create.isPending || finishing}>
        {submitLabel}
      </Button>
    </div>
  );
}
