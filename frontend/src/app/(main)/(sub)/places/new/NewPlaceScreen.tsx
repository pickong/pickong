"use client";

import { MapPinPlus, Search } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { isPublicMapPlace, isStackedCluster, usePlacesInBounds, type AddressMatch, type Place, type PlaceCluster } from "@/entities/place";
import { AddressSearchPanel, CustomPlaceFlow } from "@/features/create-custom-place";
import { PlaceSearchPanel } from "@/features/place-search";
import { SavePlaceSheet } from "@/features/save-place";
import { SavedPlacePhotoStep } from "@/features/saved-place-photo";
import { routes } from "@/shared/config/routes";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { distanceMeters, type LatLngBounds } from "@/shared/lib/geo";
import { mapGridZoom, MapView, type LatLng } from "@/shared/map";
import { Button } from "@/shared/ui/Button";
import { Skeleton } from "@/shared/ui/display";
import { Screen, TopBar } from "@/shared/ui/layout";
import { useToast } from "@/shared/ui/Toast";
import { PlaceClusterSheet } from "../../../_components/PlaceClusterSheet";
import { findCluster, toClusterMarker } from "../../../_lib/clusterMarker";
import { readMapCamera } from "../../../_lib/mapSession";

/** 지도 탭에서 저장한 카메라가 없을 때(이 화면으로 바로 들어온 경우)의 기본 지역 */
const DEFAULT_CENTER: LatLng = { lat: 37.5446, lng: 127.0525 };

/**
 * 장소 직접 추가: 위에서 검색해 저장하거나, 아래 지도를 움직여 가운데 핀이 가리키는 곳에 내 장소를 만듭니다 (#312).
 * 내 장소는 바로 내 지도에 저장되고 나만 봅니다(공개 지도에 올리는 길은 내 지도 장소 카드의 제보, #311 · #517).
 * 검색으로 고른 기존 장소를 저장하거나 내 장소를 만든 뒤에는 내 사진을 올리는 단계(건너뛰기 가능)가 이어집니다 (#301).
 * 지도는 열 때마다 지도 탭에서 마지막으로 보던 위치 · 줌에서 시작합니다.
 * 검색 결과는 상위 4개 높이까지만 보이고 나머지는 스크롤되어, 아래 지도가 계속 보입니다.
 */
export function NewPlaceScreen() {
  const router = useRouter();
  const [picked, setPicked] = useState<Place | null>(null);
  /** 방금 저장한 장소 id. 있으면 사진 단계를 엽니다. created면 내 장소를 만든 경우라 사진 단계를 마치면 내 지도로 갑니다 */
  const [photoFor, setPhotoFor] = useState<{ placeId: string; created: boolean } | null>(null);
  const toast = useToast();
  /** 가운데 핀 위치와 지도 줌. null이면 아직 세션을 읽기 전이라 지도를 만들지 않습니다. 줌이 없으면 지도가 처음 멈출 때 받습니다. */
  const [camera, setCamera] = useState<{ center: LatLng; zoom?: number } | null>(null);
  const [bounds, setBounds] = useState<LatLngBounds | null>(null);
  // 같은 줌에서는 지도를 옮겨도 묶음이 바뀌지 않게 줌을 함께 보냅니다. 줌을 알기 전에는 조회하지 않습니다.
  const mapZoom = camera?.zoom;
  const { data: nearby } = usePlacesInBounds(mapZoom === undefined ? null : bounds, "ALL", { zoom: mapZoom === undefined ? undefined : mapGridZoom(mapZoom) });
  /** 목록으로 열어 둔 묶음 (확대해도 나뉘지 않는 묶음) */
  const [openCluster, setOpenCluster] = useState<PlaceCluster | null>(null);
  const [mapFocus, setMapFocus] = useState<{ key: string; position: LatLng; bounds?: LatLngBounds } | null>(null);
  /**
   * 주소로 위치 찾기 (#629): 시트로 열어 지도는 그대로 두고, 고르면 그 위치로 지도를 옮깁니다(focus).
   * 결과를 고르지 않고 닫으면 지도와 핀은 마지막 위치 그대로입니다. 위치는 건물 기준이라 사용자가 핀을 맞춥니다.
   */
  const [addressOpen, setAddressOpen] = useState(false);
  const [foundAddress, setFoundAddress] = useState<AddressMatch | null>(null);
  /**
   * 고른 주소로 지도가 옮겨 가는 중. 이동 중에는 가운데 핀 좌표(camera.center)가 아직 예전 값이라
   * 이동이 끝나 onCameraChange가 새 중심을 넘길 때까지 확정 버튼을 막습니다.
   */
  const [moving, setMoving] = useState(false);
  /** 지도에서 고른 위치 → 이름 · 설명 입력 단계 */
  const [custom, setCustom] = useState<LatLng | null>(null);
  /** 내 장소를 만들었으면 화면이 숨겨질 때 입력 단계를 닫아, 다시 열 때 지도부터 시작합니다. (작성 중이면 유지) */
  const submittedRef = useRef(false);

  /**
   * cacheComponents(Activity)는 화면을 숨겨도 state를 유지하므로, 숨길 때 비우고 다시 열 때 새로 읽습니다.
   * layout effect로 읽으면 지도 탭이 숨겨지며 저장하는 마지막 카메라보다 먼저 실행되어 낡은 값을 얻습니다.
   */
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- SSR에 없는 sessionStorage를 화면이 열릴 때마다 읽어야 합니다.
    setCamera(readMapCamera() ?? { center: DEFAULT_CENTER });
    return () => {
      setCamera(null);
      setAddressOpen(false);
      setFoundAddress(null);
      setMapFocus(null);
      setMoving(false);
      if (submittedRef.current) {
        submittedRef.current = false;
        setCustom(null);
      }
    };
  }, []);

  /** 묶음은 확대하고(나뉘지 않으면 목록), 장소는 바로 저장 시트를 엽니다. */
  const selectMarker = (id: string) => {
    const cluster = findCluster(nearby.clusters, id);
    if (!cluster) {
      const found = nearby.places.find((p) => p.id === id);
      setPicked(found && !isPublicMapPlace(found) ? found : null);
    }
    else if (isStackedCluster(cluster)) setOpenCluster(cluster);
    else setMapFocus({ key: `cluster:${cluster.id}:${Date.now()}`, position: cluster.location, bounds: cluster.bounds });
  };

  /**
   * 사진 단계를 마치거나 건너뛰거나 시트를 닫으면: 내 장소를 만든 경우는 내 지도로, 검색해서 저장한 경우는 이 화면에 남습니다.
   * 시트 닫기도 건너뛰기와 같게 내 지도로 보냅니다. 장소는 이미 만들어져 있어서, 입력 화면에 남기면
   * '내 장소 만들기'를 다시 눌러 같은 장소가 또 생길 수 있기 때문입니다.
   */
  const finishPhotoStep = () => {
    const created = photoFor?.created;
    setPhotoFor(null);
    if (!created) return;
    submittedRef.current = true;
    toast({ message: "내 장소를 만들었어요", detail: "내 지도에 저장됐어요. 나만 볼 수 있어요." });
    router.replace(routes.map());
  };

  if (custom) {
    return (
      <Screen>
        <TopBar title="내 장소 만들기" onBack={() => setCustom(null)} />
        <div className="px-5 pt-2 pb-8">
          <CustomPlaceFlow
            location={custom}
            onRepick={() => setCustom(null)}
            submitLabel="내 장소 만들기"
            onCreated={(place) => setPhotoFor({ placeId: place.id, created: true })}
          />
        </div>
        <BottomSheet open={!!photoFor} onClose={finishPhotoStep} title="사진 추가 (선택)">
          {photoFor && <SavedPlacePhotoStep placeId={photoFor.placeId} onDone={finishPhotoStep} />}
        </BottomSheet>
      </Screen>
    );
  }

  return (
    <Screen>
      <TopBar title="장소 직접 추가" backHref={routes.map()} />
      <div className="px-5 pt-2">
        <PlaceSearchPanel autoFocus compactResults onSelect={setPicked} />
      </div>

      <div className="mt-3 flex flex-1 flex-col">
        <div className="flex items-start gap-3 px-5 pb-2">
          <p className="flex-1 text-[12px] text-ink-sub">
            {foundAddress
              ? `‘${foundAddress.buildingName ?? foundAddress.roadAddress}’ 근처로 옮겼어요. 가운데 핀을 정확한 곳에 맞춰 주세요.`
              : "지도를 움직여 가운데 핀을 원하는 곳에 맞추면 그 위치에 내 장소를 만들어요. 점으로 보이는 장소는 눌러서 바로 저장할 수 있어요."}
          </p>
          <Button variant="secondary" size="sm" icon={<Search size={15} />} className="shrink-0" onClick={() => setAddressOpen(true)}>
            주소로 찾기
          </Button>
        </div>
        {camera ? (
          <MapView
            className="min-h-[300px] flex-1"
            center={camera.center}
            zoom={camera.zoom}
            metersPerPixel={2.4}
            crosshair
            onCenterChange={(center) => setCamera((prev) => prev && { ...prev, center })}
            // 묶음 확대 · 주소 이동(focus) 중에는 onCenterChange가 오지 않으므로, 이동이 끝난 중심도 반영합니다.
            // 이동이 끝나면 쓴 focus를 비웁니다. 남겨 두면 입력 단계에서 '좌표 다시 선택'으로 돌아와 지도를 새로 그릴 때
            // 그 위치로 다시 옮겨 가서, 사용자가 맞춘 핀 위치를 잃습니다.
            onCameraChange={({ center, zoom }) => {
              setCamera((prev) => prev && { center, zoom });
              setMapFocus(null);
              setMoving(false);
            }}
            onBoundsChange={setBounds}
            focus={mapFocus}
            markers={[
              ...nearby.clusters.map(toClusterMarker),
              ...nearby.places.map((p) => ({ id: p.id, position: p.location, title: p.name, tone: "poi" as const })),
            ]}
            onMarkerClick={selectMarker}
            caption="가운데 핀 위치에 내 장소 만들기"
          />
        ) : (
          <Skeleton className="min-h-[300px] flex-1 rounded-none" />
        )}
      </div>

      <div className="sticky bottom-0 z-20 bg-bg/95 px-5 pt-3 pb-[calc(16px+env(safe-area-inset-bottom))] backdrop-blur">
        <p className="mb-2 text-center text-[12px] text-ink-faint tabular-nums">
          {moving ? "주소 위치로 옮기는 중…" : camera ? `${camera.center.lat.toFixed(5)}, ${camera.center.lng.toFixed(5)}` : "\u00a0"}
        </p>
        <Button
          block
          icon={<MapPinPlus size={18} />}
          disabled={!camera || moving}
          onClick={() => camera && !moving && setCustom(camera.center)}
        >
          이 위치에 내 장소 만들기
        </Button>
      </div>

      <PlaceClusterSheet
        cluster={openCluster}
        onClose={() => setOpenCluster(null)}
        onSelect={(place) => {
          setOpenCluster(null);
          if (!isPublicMapPlace(place)) setPicked(place);
        }}
      />

      <SavePlaceSheet
        open={!!picked}
        onClose={() => setPicked(null)}
        places={picked ? [picked] : []}
        source={{ type: "SEARCH", refId: null, label: "직접 검색해서 저장" }}
        onSaved={() => picked && setPhotoFor({ placeId: picked.id, created: false })}
      />

      <BottomSheet open={addressOpen} onClose={() => setAddressOpen(false)} title="주소로 찾기">
        {addressOpen && (
          <AddressSearchPanel
            onLocate={(location, address) => {
              setAddressOpen(false);
              setFoundAddress(address);
              // 이미 그 자리면 지도가 움직이지 않아 이동 끝 알림이 오지 않으므로 옮기지 않습니다
              if (camera && distanceMeters(camera.center, location) < 1) return;
              // 이동 중에는 onCenterChange가 오지 않고, 이동이 끝나면 onCameraChange가 가운데 핀 좌표를 맞춥니다
              setMoving(true);
              setMapFocus({ key: `address:${address.id}:${Date.now()}`, position: location });
            }}
            onClose={() => setAddressOpen(false)}
          />
        )}
      </BottomSheet>

      <BottomSheet open={!!photoFor} onClose={finishPhotoStep} title="사진 추가 (선택)">
        {photoFor && <SavedPlacePhotoStep placeId={photoFor.placeId} onDone={finishPhotoStep} />}
      </BottomSheet>
    </Screen>
  );
}
