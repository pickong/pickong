"use client";

import { ChevronDown, ChevronUp, Images, Info, Link2, LocateFixed, MapPinPlus, Settings } from "lucide-react";
import Link from "next/link";
import { memo, useEffect, useMemo, useState, useSyncExternalStore, type ReactNode } from "react";
import {
  categoryLabel,
  categoryPin,
  savedPinIcon,
  DEFAULT_PIN_COLORS,
  formatHours,
  isPublicMapPlace,
  isStackedCluster,
  placeWithDisplayPhoto,
  savedPinSwatch,
  usePinColors,
  useSystemPlaces,
  systemPinSwatch,
  type MapPlace,
  type Place,
  type PlaceCategory,
  type SavedPlace,
} from "@/entities/place";
import { useFeedPlacesInBounds } from "@/entities/post";
import { CollectionAddSheet, PlaceSaveToggle, SavePlaceButton, SavePlaceSheet } from "@/features/save-place";
import { routes } from "@/shared/config/routes";
import { cn } from "@/shared/lib/cn";
import { getCurrentPosition, type LatLng, type LatLngBounds } from "@/shared/lib/geo";
import { mapGridZoom, MapView, useLabelWidth, type MapMarker } from "@/shared/map";
import { BottomSheet } from "@/shared/ui/BottomSheet";
import { Button, ButtonLink } from "@/shared/ui/Button";
import { Badge, Skeleton, Thumb } from "@/shared/ui/display";
import { useToast } from "@/shared/ui/Toast";
import { SubmitPlaceHint } from "../../../_components/SubmitPlaceHint";
import { VisitToggleButton } from "./VisitToggleButton";
import {
  DEFAULT_MAP_ZOOM,
  hasBootstrappedMapGps,
  getMapSessionSnapshot,
  getServerMapSessionSnapshot,
  markMapGpsBootstrapped,
  subscribeMapSession,
  writeMapCamera,
  writeUserLocation,
  type MapCamera,
  type MapSessionState,
} from "../../../_lib/mapSession";
import { readAutoLocate } from "../../../_lib/locationPreference";
import { findBuilding, markerToHighlight, toBuildingMarker } from "../_lib/buildingMarker";
import { buildingOf, COMPLEX_BUILDING_LABEL, groupComplexBuildings, type ComplexBuilding } from "../_lib/complexBuildings";
import { layerLoadErrorMessage, mapLayers, type MapScope } from "../_lib/mapScope";
import { POI, selectionAfterSave } from "../_lib/mapSelection";
import { nearbyToShow, systemPlaceView, type PickedPlace } from "../_lib/nearbyToShow";
import { pickRepresentatives, sameIds } from "../_lib/representatives";
import { findSavedCluster, layoutSavedPins, toSavedClusterMarker, type SavedPinCluster } from "../_lib/savedPinClusters";
import { canSwitchPoiDesign, poiTitle, usePoiDesign } from "../_lib/poiDesign";
import { densityOf, individualSlots, layoutPoiLayer, previousPlacement, representativeSlots, samePlacement, toPoiMarker, type PlacedSystemPoi } from "../_lib/poiLayer";
import { ComplexBuildingSheet } from "./ComplexBuildingSheet";
import { MapDesignSwitch } from "./MapDesignSwitch";
import { PinColorSheet } from "./PinColorSheet";
import { SavedClusterSheet } from "./SavedClusterSheet";

/** 게시물 장소 핀 (#300): 사진 아이콘 원. 내 장소(카테고리 아이콘 핀) · SYSTEM 장소(카테고리 색)와 구분합니다 */
const FEED_PLACE_PIN = { colorToken: "--color-ink-sub", icon: Images } as const;

/** 범례에 색 점으로 보여 줄 카테고리 (지금 데이터가 가장 많은 순) */
const LEGEND_CATEGORIES: PlaceCategory[] = ["RESTAURANT", "CAFE", "SHOP"];

const NOTHING_SHOWN: ReadonlySet<string> = new Set();
const NOTHING_PLACED: readonly PlacedSystemPoi[] = [];

type FocusRequest = { key: string; position: LatLng; keepZoom?: boolean; bounds?: LatLngBounds } | null;

/**
 * 내 지도 (지도 우선형). 그리는 핀은 지도 표시 범위(#300)를 따릅니다.
 * - 내 장소(찜콩한 장소): 카테고리 아이콘 핀 (색은 방문 상태별 저장 핀 색, 기타는 빈 원). 숫자는 묶음 핀에만 씀. SYSTEM 대표 장소와 같은 격자 · 줌 기준으로 묶고(#437), 화면 밖 핀은 그리지 않음
 * - 게시물 장소(내가 볼 수 있는 게시물에 올라간 장소): MINE_AND_FEED · ALL에서 사진 아이콘 원
 * - SYSTEM 장소: ALL에서만, 줌 규칙에 따라 카테고리 색 원. 12~16은 격자 칸마다 대표 한 곳과 이름표, 17 이상은 전부
 * 내 장소와 겹치는 게시물 · SYSTEM 장소는 내 장소 핀으로만 그립니다.
 * 세션 최초 진입 때만 GPS로 중심을 잡고, 이후 재진입은 마지막 카메라(중심·줌)를 복원합니다.
 * 장소를 누르면 지도가 그 핀으로 옮겨지고(카드에 가리지 않게), 아래에 작은 요약 카드가 뜹니다.
 * 지도 탭 검색어를 입력하는 동안 다시 그리지 않도록 memo로 감쌉니다(#436). props는 부모가 바뀔 때만 새로 만듭니다.
 */
export const MyMapView = memo(function MyMapView({
  saved,
  savedPlaceIds,
  category,
  focus,
  scope,
  settingsReady,
}: {
  /** 필터를 거친 저장 장소 */
  saved: SavedPlace[];
  /** 저장한 모든 장소 id (일반 장소 점에서 빼기) */
  savedPlaceIds: Set<string>;
  /** 카테고리 필터: 주변 장소에도 적용 */
  category: PlaceCategory | "ALL";
  /** 검색에서 고른 장소: 그곳으로 이동하고 선택 */
  focus: Place | null;
  /** 지도 표시 범위 (#300). 내 장소만이면 게시물 · SYSTEM 장소를 조회하지 않음 */
  scope: MapScope;
  /** 저장한 표시 범위를 받았는지. 받기 전에는 게시물 · SYSTEM 장소를 조회하지 않음 */
  settingsReady: boolean;
}) {
  const toast = useToast();
  const [bounds, setBounds] = useState<LatLngBounds | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  /**
   * 고른 주변 장소와, 고를 때 SYSTEM 장소였는지 · 그때의 조회 결과 버전.
   * 지도를 옮기거나 축소해 대표에서 빠져도 선택을 유지하고, 공개 지도 장소는 다시 불러온 목록이 오면 버립니다(아래 pickedPoi).
   */
  const [picked, setPicked] = useState<{ place: MapPlace; system: boolean; version: number } | null>(null);
  /** 목록으로 열어 둔 복합 건물 (같은 주소 · 좌표의 여러 장소) */
  const [openBuilding, setOpenBuilding] = useState<ComplexBuilding | null>(null);
  /** 목록으로 열어 둔 저장 장소 묶음 (확대해도 나뉘지 않는 묶음, #437) */
  const [openSavedCluster, setOpenSavedCluster] = useState<SavedPinCluster | null>(null);
  const [expanded, setExpanded] = useState(false);
  const [legendOpen, setLegendOpen] = useState(false);
  const [pinColorOpen, setPinColorOpen] = useState(false);
  const { data: pinColors = DEFAULT_PIN_COLORS } = usePinColors();
  const [addOpen, setAddOpen] = useState(false);
  // 찜콩 시트 · 컬렉션 담기 시트는 카드 밖에서 엽니다. 찜콩한 장소는 공개 핀에서 빠져 카드가 바뀌므로, 카드 안에 두면 저장 직후 사라집니다 (#548)
  const [saveSheetFor, setSaveSheetFor] = useState<Place | null>(null);
  const [collectionFor, setCollectionFor] = useState<{ id: string; name: string } | null>(null);
  const [mapFocus, setMapFocus] = useState<FocusRequest>(null);
  const [locating, setLocating] = useState(false);
  /**
   * 클라이언트에서 세션을 읽은 뒤에만 지도를 만듭니다.
   * (SSR hydrate 때 useState(sessionStorage)는 항상 null로 고정되는 문제를 피합니다.)
   */
  const snapshot = useSyncExternalStore(subscribeMapSession, getMapSessionSnapshot, getServerMapSessionSnapshot);
  const session = useMemo(() => snapshot ? JSON.parse(snapshot) as MapSessionState : null, [snapshot]);
  const bootCamera = session?.camera ?? null;
  const userLocation = session?.userLocation ?? null;
  const bootReady = session?.bootstrapped ?? false;
  /** 최초 GPS 실패 메시지. 있으면 지도 위에 재시도 UI를 띄웁니다. */
  const [gpsBootError, setGpsBootError] = useState<string | null>(null);
  const [gpsBootRetrying, setGpsBootRetrying] = useState(false);

  // 표시 범위에 없는 층은 범위를 넘기지 않아 조회하지 않습니다 (#300).
  // SYSTEM 장소는 충분히 확대했을 때만 조회합니다.
  const zoom = bootCamera?.zoom ?? DEFAULT_MAP_ZOOM;
  const layers = mapLayers(scope, settingsReady);
  const feedQuery = useFeedPlacesInBounds(layers.feed ? bounds : null, category);
  // 줌별 SYSTEM 장소 모습: 11 이하 숨김 · 12~16 격자 칸마다 대표 한 곳 · 17 이상 전부 (#255)
  const systemView = layers.system && bounds ? systemPlaceView(zoom) : "hidden";
  const systemEnabled = systemView !== "hidden";
  const systemQuery = useSystemPlaces(systemEnabled ? bounds : null, category, systemView === "representative" ? mapGridZoom(zoom) : null);
  // 조회 실패: 실패한 층은 빈 목록으로 그리고(내 장소 핀은 그대로) 지도 위에 안내 + 다시 시도
  const layerError = layerLoadErrorMessage({ feed: feedQuery.isError, system: systemQuery.isError });
  const feedPlaces = feedQuery.data;
  const feedInBounds = useMemo(() => feedPlaces.map((fp) => fp.place), [feedPlaces]);
  const { representative, cells: systemCells } = systemQuery.data;
  // SYSTEM 장소 디자인. current가 아니면 작은 아이콘으로 바꾸고, 겹치지 않는 자리를 계산합니다(poiLayer.ts)
  const design = usePoiDesign();
  const labelWidth = useLabelWidth();

  /**
   * 칸마다 그릴 SYSTEM 장소. 이미 보이던 곳을 되도록 그대로 두려고 앞 화면에서 그린 장소를 기억합니다(representatives.ts).
   * 카테고리 · 표시 범위(컬렉션 선택 포함) · 검색에서 고른 장소가 바뀌면 기억을 비우고 처음부터 고릅니다.
   * 저장 · 저장 취소 · 게시물 장소 변경은 그 장소가 든 칸만 다시 고르면 되므로 비우지 않습니다.
   */
  const representativeKey = JSON.stringify([category, scope, focus?.id ?? null, design]);
  const [remembered, setRemembered] = useState({ key: representativeKey, ids: NOTHING_SHOWN, placed: NOTHING_PLACED });
  const shown = remembered.key === representativeKey ? remembered.ids : NOTHING_SHOWN;
  const shownPlaced = remembered.key === representativeKey ? remembered.placed : NOTHING_PLACED;
  // 저장 · 게시물 핀으로 그리는 장소
  const pinIds = useMemo(() => new Set([...savedPlaceIds, ...feedInBounds.map((p) => p.id)]), [savedPlaceIds, feedInBounds]);
  const { systemPlaces, drawnIds } = useMemo(() => {
    // 작은 아이콘은 대표를 아래 layoutPoiLayer에서 고릅니다. 여기서는 골라 둔 장소만 고정 마커로 남깁니다
    if (design !== "current" && representative) {
      const selected = systemCells.flat().filter((c) => POI + c.place.id === selectedId).map((c) => c.place);
      return { systemPlaces: selected, drawnIds: NOTHING_SHOWN };
    }
    const systemPlaces = bounds
      ? pickRepresentatives(systemCells, {
          bounds,
          usable: (p) => !pinIds.has(p.id) && (category === "ALL" || p.category === category),
          shown,
        })
      : [];
    return { systemPlaces, drawnIds: new Set([...pinIds, ...systemPlaces.map((p) => p.id)]) };
  }, [systemCells, bounds, pinIds, category, shown, design, representative, selectedId]);
  // 불러오는 동안에는 기억을 바꾸지 않습니다. 이전 카테고리의 결과로 고른 장소가 계속 남거나, 저장을 취소한 장소가 후보로 돌아오기 전에 잊히지 않게 합니다.
  if (design === "current" && !systemQuery.isFetching && (remembered.key !== representativeKey || !sameIds(shown, drawnIds))) {
    setRemembered({ key: representativeKey, ids: drawnIds, placed: NOTHING_PLACED });
  }
  /** 장소를 가져온 쿼리의 조회 결과 버전 */
  const versionOf = (system: boolean) => (system ? systemQuery.dataUpdatedAt : feedQuery.dataUpdatedAt);
  /**
   * 고른 장소를 계속 그릴지. 공개 지도 장소는 그 장소를 가져온 쿼리가 다시 불러오면 버립니다(새 목록에 있으면 거기서 그려짐).
   * 축소해 SYSTEM 쿼리가 꺼진 동안에는 비교할 새 목록이 없으므로 고른 SYSTEM 장소를 그대로 둡니다.
   */
  const pickedFresh = !!picked && (!isPublicMapPlace(picked.place)
    || (picked.system && !systemEnabled)
    || picked.version === versionOf(picked.system));
  const pickedPoi = useMemo<PickedPlace | null>(
    () => (picked && pickedFresh ? { place: picked.place, system: picked.system } : null),
    [picked, pickedFresh],
  );

  const applyGpsPosition = (position: LatLng, focusKey: string) => {
    const camera: MapCamera = { center: position, zoom: DEFAULT_MAP_ZOOM };
    writeMapCamera(camera);
    writeUserLocation(position);
    setMapFocus({ key: focusKey, position });
    setGpsBootError(null);
  };

  /**
   * cacheComponents(Activity) 복귀 시 외부 저장소 구독이 최신 세션을 다시 읽습니다.
   * 별도의 복사 상태를 유지하지 않아 낡은 카메라 값으로 세션을 덮어쓰지 않습니다.
   */

  // 세션 최초 진입만 GPS → 카메라 확정 후에 MapView를 마운트합니다.
  // '지도를 열 때 내 위치로 이동'을 껐으면(설정 > 위치 권한, #482) 위치를 읽지 않고 기본 지역으로 엽니다.
  useEffect(() => {
    if (hasBootstrappedMapGps()) return;
    if (!readAutoLocate()) {
      markMapGpsBootstrapped();
      return;
    }

    let cancelled = false;

    async function boot() {
      try {
        const position = await getCurrentPosition();
        if (cancelled) return;
        // Strict Mode 재마운트에도 살아남도록 세션에 먼저 남깁니다.
        const camera: MapCamera = { center: position, zoom: DEFAULT_MAP_ZOOM };
        writeMapCamera(camera);
        writeUserLocation(position);
      } catch (err) {
        if (cancelled) return;
        // 권한 거부·실패 → MapView 기본 지역 + 재시도 안내.
        setGpsBootError(err instanceof Error ? err.message : "위치를 불러오지 못했어요.");
      } finally {
        if (!cancelled) {
          markMapGpsBootstrapped();
        }
      }
    }

    void boot();
    return () => {
      cancelled = true;
    };
  }, []);

  /** 팬·줌 결과를 저장하면 외부 저장소 구독을 통해 지도 props도 갱신됩니다. */
  const persistCamera = (camera: MapCamera) => {
    writeMapCamera(camera);
  };

  /** 최초 GPS가 실패한 뒤, 같은 화면에서 위치를 다시 요청합니다. */
  const retryGpsBoot = async () => {
    if (gpsBootRetrying) return;
    setGpsBootRetrying(true);
    try {
      const position = await getCurrentPosition();
      applyGpsPosition(position, `gps-retry:${position.lat},${position.lng}:${Date.now()}`);
    } catch (err) {
      setGpsBootError(err instanceof Error ? err.message : "위치를 불러오지 못했어요.");
    } finally {
      setGpsBootRetrying(false);
    }
  };

  // 검색에서 장소를 고르면 그 장소로 이동해 선택 (렌더 중 상태 보정: 고른 장소가 바뀐 경우에만)
  const [focusedId, setFocusedId] = useState<string | null>(null);
  if (focus && focus.id !== focusedId) {
    setFocusedId(focus.id);
    const mine = saved.find((s) => s.place.id === focus.id);
    setSelectedId(mine ? mine.id : POI + focus.id);
    setExpanded(false);
    setMapFocus({ key: `pick:${focus.id}`, position: focus.location });
  }

  const nearby = useMemo(
    () =>
      nearbyToShow(feedInBounds, systemPlaces, {
        mineOnly: scope === "MINE_ONLY",
        savedPlaceIds,
        category,
        picked: pickedPoi,
        focus,
      }),
    [feedInBounds, systemPlaces, scope, savedPlaceIds, category, pickedPoi, focus],
  );
  // 주소와 좌표가 모두 같은 장소들은 복합 건물 하나로 그립니다 (확대해도 나뉘지 않으므로)
  // 줌 12~16의 대표 장소는 개수 배지 없이 그 장소로만 그립니다. 게시물 장소끼리는 그대로 묶습니다
  const complex = useMemo(
    () => groupComplexBuildings(nearby.places, representative ? nearby.systemIds : undefined),
    [nearby, representative],
  );

  // 찜콩한 핀도 SYSTEM 핀과 같은 기준으로 묶고, 화면 밖 핀은 그리지 않습니다(#437). 선택한 핀은 묶지 않습니다.
  const keepSavedIds = useMemo(() => new Set(selectedId && !selectedId.startsWith(POI) ? [selectedId] : []), [selectedId]);
  const savedLayout = useMemo(() => layoutSavedPins(saved, bounds, zoom, keepSavedIds), [saved, bounds, zoom, keepSavedIds]);

  /** 카테고리 원 · 저장 핀 · 묶음 · 게시물 · 건물 마커. current가 아니면 고른 곳이 아닌 SYSTEM 장소를 뺍니다(placedPois로 그림) */
  const pinnedPoi = useMemo(() => new Set([selectedId, pickedPoi && POI + pickedPoi.place.id, focus && POI + focus.id]), [selectedId, pickedPoi, focus]);
  const isSymbol = useMemo(() => {
    const single = (p: MapPlace) => design !== "current" && nearby.systemIds.has(p.id) && !pinnedPoi.has(POI + p.id);
    return { single, building: (b: ComplexBuilding) => b.places.every(single) };
  }, [design, nearby.systemIds, pinnedPoi]);

  // 렌더링마다 배열이 새로 생기면 지도가 매번 모든 마커를 비교하므로, 내용이 바뀔 때만 만듭니다.
  const pinMarkers = useMemo<MapMarker[]>(
    () => [
      // SYSTEM 장소는 카테고리 색 · 아이콘 원(대표 장소는 이름표도), 게시물 장소는 사진 아이콘 원 (#300)
      ...complex.singles.filter((p) => !isSymbol.single(p)).map((p): MapMarker => ({
        id: POI + p.id,
        position: p.location,
        title: p.name,
        tone: "place",
        ...(nearby.systemIds.has(p.id)
          ? { appearance: categoryPin(p.category, pinColors.system), alwaysShowTitle: representative }
          : { appearance: FEED_PLACE_PIN }),
        // 검색에서 고른 장소는 다른 곳을 골라도 저장 핀에 가리지 않게 합니다
        ...(design !== "current" && p.id === focus?.id && { onTop: true }),
      })),
      // 복합 건물: 둥근 사각형 + 건물 아이콘, 배지는 장소 수
      ...complex.buildings.filter((b) => !isSymbol.building(b)).map(toBuildingMarker),
      // 저장 장소 묶음은 저장 핀(가고 싶은 곳) 색 숫자 원
      ...savedLayout.clusters.map((c) => toSavedClusterMarker(c, savedPinSwatch(pinColors.saved, "WANT_TO_GO"))),
      // 저장 핀은 회원이 방문 상태별로 고른 색 (핀 색상 설정), 안에는 장소 카테고리 아이콘(기타는 빈 원)
      ...savedLayout.singles.map((s) => ({
        id: s.id,
        position: s.place.location,
        title: s.place.name,
        icon: savedPinIcon(s.place.category),
        tone: s.visitStatus === "VISITED" ? ("muted" as const) : ("primary" as const),
        pinColor: savedPinSwatch(pinColors.saved, s.visitStatus),
      })),
    ],
    [nearby.systemIds, representative, complex, savedLayout, pinColors, isSymbol, design, focus],
  );

  /**
   * current가 아닌 디자인에서 작은 아이콘으로 그릴 SYSTEM 장소와 이름표 자리.
   * 새 범위의 장소를 받는 동안에는 이전 자리를 그대로 두어, 한 번 옮길 때 마커를 두 번 고쳐 그리지 않습니다.
   */
  const waiting = systemQuery.isPlaceholderData || feedQuery.isPlaceholderData;
  const placedPois = useMemo(() => {
    if (design === "current" || !systemEnabled || !bounds || !labelWidth) return NOTHING_PLACED;
    const drawnAsPin = new Set([...pinIds, ...nearby.places.filter((p) => !isSymbol.single(p)).map((p) => p.id)]);
    const usable = (p: MapPlace) => !drawnAsPin.has(p.id) && (category === "ALL" || p.category === category);
    if (waiting) return shownPlaced.filter(({ item }) => usable(item.place));
    const gridZoom = mapGridZoom(zoom);
    const slots = representative
      // 고른 장소가 든 칸은 그 장소가 이미 대표입니다
      ? representativeSlots(systemCells.filter((cell) => !cell.some((c) => pinnedPoi.has(POI + c.place.id))), gridZoom, { bounds, usable, shown })
      : individualSlots(complex.singles.filter(isSymbol.single), complex.buildings.filter(isSymbol.building), gridZoom, shown);
    return layoutPoiLayer(slots, {
      bounds, zoom, fixed: pinMarkers, selectedId, previous: previousPlacement(shown, shownPlaced, complex.buildings), labelWidth, titleStyle: poiTitle(design).style, density: densityOf(design, zoom), userLocation,
    });
  }, [design, systemEnabled, bounds, labelWidth, pinIds, nearby.places, isSymbol, category, waiting, shownPlaced, zoom, representative, systemCells, pinnedPoi, shown, complex, pinMarkers, selectedId, userLocation]);
  if (design !== "current" && !systemQuery.isFetching && !waiting) {
    // 핀으로 그린 장소도 기억해, 선택을 풀거나 저장을 취소하면 그 장소가 먼저 돌아오게 합니다
    const ids = new Set([...pinIds, ...nearby.places.filter((p) => !isSymbol.single(p)).map((p) => p.id), ...placedPois.map(({ item }) => item.place.id)]);
    if (remembered.key !== representativeKey || !sameIds(shown, ids) || !samePlacement(shownPlaced, placedPois)) {
      setRemembered({ key: representativeKey, ids, placed: placedPois });
    }
  }
  const markers = useMemo(
    () => (placedPois.length ? [...placedPois.map((p) => toPoiMarker(p, pinColors.system, poiTitle(design))), ...pinMarkers] : pinMarkers),
    [placedPois, pinMarkers, pinColors.system, design],
  );
  /** 지도에 그린 주변 장소와, 그중 SYSTEM 장소인지 */
  const pois = useMemo(() => {
    const known = new Set(nearby.places.map((p) => p.id));
    return [...nearby.places, ...placedPois.map(({ item }) => item.place).filter((p) => !known.has(p.id))];
  }, [nearby.places, placedPois]);
  const isSystem = (id: string) => nearby.systemIds.has(id) || placedPois.some(({ item }) => item.place.id === id);

  // 공개 장소를 찜콩하면 공개 핀에서 빠지고 내 찜콩 핀이 되므로, 선택도 내 찜콩 장소로 옮겨 카드를 닫지 않습니다 (#548)
  const movedSelection = selectionAfterSave(selectedId, saved);
  if (movedSelection) setSelectedId(movedSelection);
  const selectedSaved = saved.find((s) => s.id === selectedId) ?? null;
  const selectedPoi = selectedId?.startsWith(POI) ? (pois.find((p) => POI + p.id === selectedId) ?? null) : null;
  /** 지도에서 강조할 마커. 고른 장소가 복합 건물 안에 있으면 그 건물 마커입니다. */
  const selectedBuilding = selectedPoi ? buildingOf(complex.buildings, selectedPoi.id) : null;
  const markerSelectedId = markerToHighlight(selectedId, selectedBuilding);

  /** 지도 빈 곳을 누르면 하단 장소 카드를 닫습니다. */
  const clearSelection = () => {
    setSelectedId(null);
    setPicked(null);
    setExpanded(false);
  };

  // 핀을 누르면 선택하고, 카드에 가리지 않도록 지도를 그 핀으로 옮깁니다 (축척은 그대로). 같은 핀을 다시 누르면 선택 해제
  // 숫자 원(저장 장소 묶음)을 누르면 그 범위로 확대하고, 확대해도 나뉘지 않으면 목록을 엽니다.
  const select = (id: string) => {
    // 복합 건물을 누르면 그 건물의 장소 목록을 엽니다.
    const building = findBuilding(complex.buildings, id);
    if (building) {
      clearSelection();
      setOpenBuilding(building);
      return;
    }
    // 저장 장소 묶음: 그 범위로 확대하고, 확대해도 나뉘지 않으면 목록을 엽니다.
    const savedCluster = findSavedCluster(savedLayout.clusters, id);
    if (savedCluster) {
      clearSelection();
      if (isStackedCluster(savedCluster)) setOpenSavedCluster(savedCluster);
      else setMapFocus({ key: `saved-cluster:${savedCluster.id}:${Date.now()}`, position: savedCluster.location, bounds: savedCluster.bounds });
      return;
    }
    if (id === selectedId) {
      clearSelection();
      return;
    }
    setSelectedId(id);
    setExpanded(false);
    const poi = pois.find((p) => POI + p.id === id) ?? null;
    setPicked(poi ? { place: poi, system: isSystem(poi.id), version: versionOf(isSystem(poi.id)) } : null);
    const place = poi ?? saved.find((s) => s.id === id)?.place;
    if (place) setMapFocus({ key: `tap:${id}:${Date.now()}`, position: place.location, keepZoom: true });
  };

  /** 저장 장소 묶음 목록에서 고르면 그 저장 핀을 선택합니다(선택한 핀은 묶지 않으므로 낱개로 보입니다). */
  const selectSavedFromList = (s: SavedPlace) => {
    setOpenSavedCluster(null);
    setSelectedId(s.id);
    setPicked(null);
    setExpanded(false);
    setMapFocus({ key: `tap:${s.id}:${Date.now()}`, position: s.place.location, keepZoom: true });
  };

  /** 복합 건물 목록에서 장소를 고릅니다. 저장한 장소면 그 핀을 선택합니다. */
  const selectFromList = (place: MapPlace) => {
    const mine = saved.find((s) => s.place.id === place.id);
    setOpenBuilding(null);
    setSelectedId(mine ? mine.id : POI + place.id);
    const system = nearby.systemIds.has(place.id);
    setPicked(mine ? null : { place, system, version: versionOf(system) });
    setExpanded(false);
    setMapFocus({ key: `tap:${place.id}:${Date.now()}`, position: place.location, keepZoom: true });
  };

  /** 버튼을 누를 때마다 GPS를 읽고 지도 중심을 그곳으로 옮깁니다. 조회 중에는 중복 클릭을 막습니다. */
  const goToMyLocation = async () => {
    if (locating) return;
    setLocating(true);
    try {
      const position = await getCurrentPosition();
      writeUserLocation(position);
      setMapFocus({ key: `me:${position.lat},${position.lng}:${Date.now()}`, position });
    } catch (err) {
      toast({
        message: "위치를 찾지 못했어요",
        detail: err instanceof Error ? err.message : undefined,
      });
    } finally {
      setLocating(false);
    }
  };

  if (!bootReady) {
    return <Skeleton className="h-[calc(100dvh-250px)] min-h-[360px] rounded-none" />;
  }

  return (
    <div className="relative">
      {/* 범례는 작은 안내 버튼으로 접어 지도를 덜 가리게 */}
      <div className="absolute top-3 left-3 z-10">
        <button
          type="button"
          onClick={() => setLegendOpen((v) => !v)}
          aria-expanded={legendOpen}
          aria-label="지도 표시 안내"
          className="inline-flex size-8 items-center justify-center rounded-full bg-white/95 text-ink-sub shadow-sm"
        >
          <Info size={16} />
        </button>
        {legendOpen && (
          <div className="mt-1.5 space-y-1 rounded-lg bg-white/95 px-3 py-2 text-[11px] text-ink shadow-sm">
            <p className="flex items-center gap-1.5">
              <span
                className="size-2.5 rounded-full border border-line"
                style={{ backgroundColor: `var(${savedPinSwatch(pinColors.saved, "WANT_TO_GO").colorToken})` }}
              />{" "}
              내가 저장한 곳
            </p>
            <p className="flex items-center gap-1.5 text-ink-sub">
              <span className="size-2 rounded-full bg-ink-faint" /> 주변 장소
            </p>
            <p className="flex items-center gap-1.5 text-ink-sub">
              <span className="flex -space-x-0.5" aria-hidden>
                {LEGEND_CATEGORIES.map((category) => (
                  <span
                    key={category}
                    className="size-2.5 rounded-full border border-white"
                    style={{ backgroundColor: `var(${systemPinSwatch(pinColors.system, category).colorToken})` }}
                  />
                ))}
              </span>
              카테고리별 장소 (확대하면 더 보여요)
            </p>
            <p className="flex items-center gap-1.5 text-ink-sub">
              <span className="size-2.5 rounded-[3px] border border-white bg-pin-complex" aria-hidden />
              {COMPLEX_BUILDING_LABEL} (한 건물에 여러 장소)
            </p>
            <p className="flex items-center gap-1.5 text-ink-sub">
              <span
                className="inline-flex size-4 items-center justify-center rounded-full text-[9px] font-bold"
                style={{
                  backgroundColor: `var(${savedPinSwatch(pinColors.saved, "WANT_TO_GO").colorToken})`,
                  color: `var(${savedPinSwatch(pinColors.saved, "WANT_TO_GO").textColorToken})`,
                }}
              >
                9
              </span>
              내가 저장한 곳이 모여 있는 수
            </p>
            <p className="flex items-center gap-1.5 text-ink-sub">
              <span className="size-2.5 rounded-full border border-white bg-map-me" /> 내 위치
            </p>
          </div>
        )}
      </div>
      <MapView
        className="h-[calc(100dvh-250px)] min-h-[360px]"
        center={bootCamera?.center}
        zoom={bootCamera?.zoom}
        markers={markers}
        selectedId={markerSelectedId}
        onMarkerClick={select}
        onMapClick={clearSelection}
        onBoundsChange={setBounds}
        onCameraChange={persistCamera}
        focus={mapFocus}
        userLocation={userLocation}
        caption={undefined}
      >
        {canSwitchPoiDesign && <MapDesignSwitch />}
        {layerError && (
          <div role="alert" className="absolute inset-x-12 top-3 z-10 flex items-center justify-between gap-2 rounded-card bg-bg px-3 py-2 text-[12px] text-ink-sub">
            {layerError}
            <button type="button" className="font-medium text-primary-deep" onClick={() => {
              if (feedQuery.isError) void feedQuery.refetch();
              if (systemQuery.isError) void systemQuery.refetch();
            }}>다시 시도</button>
          </div>
        )}
        {gpsBootError && (
          <div className="absolute inset-0 z-20 flex flex-col items-center justify-center gap-3 bg-map-land/95 px-6 text-center">
            <p className="text-[13px] text-ink-sub">{gpsBootError}</p>
            <div className="flex flex-col items-stretch gap-2 sm:flex-row sm:items-center">
              <Button type="button" size="sm" onClick={retryGpsBoot} disabled={gpsBootRetrying} aria-busy={gpsBootRetrying}>
                다시 시도
              </Button>
              <Button type="button" size="sm" variant="ghost" onClick={() => setGpsBootError(null)} disabled={gpsBootRetrying}>
                기본 지역으로 보기
              </Button>
            </div>
          </div>
        )}
        {/*
          핀 색상 설정: 범례 버튼과 같은 모양으로, 확대 · 축소 버튼의 반대편(왼쪽 아래)에 둡니다 (#576).
          축소 버튼(지도 아래에서 bottom-8, 높이 9)과 세로 가운데를 맞춥니다. 네이버 로고(왼쪽 아래 끝)보다는 위입니다.
        */}
        <div className="absolute bottom-8 left-3 z-10 flex h-9 items-center">
          <button
            type="button"
            onClick={() => setPinColorOpen(true)}
            aria-label="핀 색상 설정"
            aria-haspopup="dialog"
            className="inline-flex size-8 items-center justify-center rounded-full bg-white/95 text-ink-sub shadow-sm"
          >
            <Settings size={16} />
          </button>
        </div>
        <button
          type="button"
          onClick={goToMyLocation}
          disabled={locating || !!gpsBootError}
          aria-label="내 위치로 이동"
          aria-busy={locating}
          className={cn(
            "absolute right-3 bottom-28 z-10 inline-flex size-9 items-center justify-center rounded-lg border border-line bg-white text-ink shadow-sm active:bg-fill disabled:pointer-events-none disabled:opacity-60",
            userLocation && "text-map-me",
          )}
        >
          <LocateFixed size={18} className={cn(locating && "animate-pulse")} />
        </button>
      </MapView>

      {selectedSaved && (
        <PlaceCard
          // 내가 올린 사진이 있으면 기본 사진 대신 보여 줍니다 (#301)
          place={placeWithDisplayPhoto(selectedSaved)}
          expanded={expanded}
          onToggle={() => setExpanded((v) => !v)}
          action={<PlaceSaveToggle place={selectedSaved.place} savedId={selectedSaved.id} />}
          badge={selectedSaved.visitStatus === "VISITED" ? <Badge tone="neutral">방문 완료</Badge> : null}
          // 제보 진입점은 카드를 펼치지 않아도 보이게 둡니다 (#517)
          footer={<SubmitPlaceHint saved={selectedSaved} className="mt-2" />}
        >
          <p className="truncate text-[12px] text-ink-faint">{selectedSaved.source.label}</p>
          <div className="mt-3">
            <VisitToggleButton saved={selectedSaved} />
          </div>
          <div className="mt-2 grid grid-cols-2 gap-2">
            <ButtonLink href={routes.newPlan([selectedSaved.place.id])} size="md">
              일정에 추가
            </ButtonLink>
            <Button size="md" variant="secondary" onClick={() => setAddOpen(true)}>
              직접 추가 / 링크
            </Button>
          </div>
          <Link href={routes.place(selectedSaved.place.id)} className="mt-2 block py-1 text-center text-[13px] font-bold text-primary-deep">
            장소 상세 보기 →
          </Link>
        </PlaceCard>
      )}

      {selectedPoi && (
        <PlaceCard
          place={selectedPoi}
          expanded={expanded}
          onToggle={() => setExpanded((v) => !v)}
          action={
            isPublicMapPlace(selectedPoi) ? (
              <PlaceSaveToggle place={selectedPoi} onSaved={() => setCollectionFor(selectedPoi)} />
            ) : (
              <SavePlaceButton place={selectedPoi} onOpen={() => setSaveSheetFor(selectedPoi)} />
            )
          }
        >
          {isPublicMapPlace(selectedPoi) ? (
            <Link href={routes.place(selectedPoi.id)} className="mt-2 block py-1 text-center text-[13px] font-bold text-primary-deep">장소 상세 보기 →</Link>
          ) : (
            <>
              <p className="text-[12px] text-ink-sub">영업 {formatHours(selectedPoi.businessHours)}</p>
              <Link href={routes.place(selectedPoi.id)} className="mt-2 block py-1 text-center text-[13px] font-bold text-primary-deep">장소 상세 보기 →</Link>
            </>
          )}
        </PlaceCard>
      )}

      <SavePlaceSheet
        open={!!saveSheetFor}
        onClose={() => setSaveSheetFor(null)}
        places={saveSheetFor ? [saveSheetFor] : []}
        source={{ type: "SEARCH", refId: null, label: "내 지도에서 발견" }}
      />
      {collectionFor && (
        <CollectionAddSheet open onClose={() => setCollectionFor(null)} place={collectionFor} title="내 지도에 저장했어요" />
      )}

      <PinColorSheet open={pinColorOpen} onClose={() => setPinColorOpen(false)} current={pinColors} />

      <ComplexBuildingSheet building={openBuilding} onClose={() => setOpenBuilding(null)} onSelect={selectFromList} />

      <SavedClusterSheet cluster={openSavedCluster} onClose={() => setOpenSavedCluster(null)} onSelect={selectSavedFromList} />

      <BottomSheet open={addOpen} onClose={() => setAddOpen(false)} title="장소 추가하기">
        <div className="space-y-2 pb-[calc(8px+env(safe-area-inset-bottom))]">
          <ButtonLink href={routes.newPlace()} variant="secondary" block icon={<MapPinPlus size={18} />}>
            장소 직접 추가
          </ButtonLink>
          <ButtonLink href={routes.importLink()} variant="secondary" block icon={<Link2 size={18} />}>
            AI 링크로 가져오기
          </ButtonLink>
        </div>
      </BottomSheet>
    </div>
  );
});

/**
 * 장소 카드: 기본은 높이 80px 남짓의 요약(사진 · 이름 · 지역/카테고리), 누르면 펼쳐서 children을 보여 줍니다.
 * action은 요약 줄 오른쪽에 늘 보이는 버튼(찜콩 등)입니다.
 */
function PlaceCard({
  place,
  expanded,
  onToggle,
  badge,
  action,
  footer,
  children,
}: {
  place: MapPlace;
  expanded: boolean;
  onToggle: () => void;
  badge?: ReactNode;
  action?: ReactNode;
  /** 접힌 상태에서도 제목 아래에 보이는 영역 */
  footer?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="absolute inset-x-3 bottom-3 z-10 rounded-card bg-bg p-3 shadow-[0_2px_16px_rgba(0,0,0,0.12)]">
      <div className="flex items-center gap-2">
        <button type="button" onClick={onToggle} aria-expanded={expanded} className="flex min-w-0 flex-1 items-center gap-3 text-left">
          {!isPublicMapPlace(place) && <Thumb src={place.imageUrl} alt="" className="size-14" />}
          <span className="min-w-0 flex-1">
            <span className="flex items-center gap-1.5">
              <span className="truncate text-[15px] font-bold">{place.name}</span>
              {badge}
            </span>
            <span className="block truncate text-[12px] text-ink-sub">
              {[isPublicMapPlace(place) ? place.address : place.region, categoryLabel(place.category)].filter(Boolean).join(" · ")}
            </span>
          </span>
          <span className="sr-only">{expanded ? "접기" : "펼치기"}</span>
          {expanded ? (
            <ChevronDown size={18} className="shrink-0 text-ink-faint" aria-hidden />
          ) : (
            <ChevronUp size={18} className="shrink-0 text-ink-faint" aria-hidden />
          )}
        </button>
        {action}
      </div>
      {footer}
      {expanded && <div className="mt-2 border-t border-line pt-2">{children}</div>}
    </div>
  );
}
