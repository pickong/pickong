"use client";

import { Folder, SlidersHorizontal } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";
import { CollectionChips, useMyCollections } from "@/entities/collection";
import { FILTER_CATEGORIES, useMapCategories, useSavedPlaces, type Place, type PlaceCategory } from "@/entities/place";
import { errorMessage } from "@/shared/api/errors";
import { routes } from "@/shared/config/routes";
import { cn } from "@/shared/lib/cn";
import { ErrorState, Skeleton } from "@/shared/ui/display";
import { SearchInput } from "@/shared/ui/form";
import { PageHeader } from "@/shared/ui/layout";
import { useToast } from "@/shared/ui/Toast";
import { useMapSettings, useSaveMapSettings } from "../_api/mapSettingsApi";
import { EMPTY_FILTER, filterSavedPlaces, isCollectionSelected, withPickedPlace, type SavedPlaceFilter } from "../_lib/filterSavedPlaces";
import {
  DEFAULT_MAP_SCOPE,
  MAP_SETTINGS_LOAD_ERROR,
  mapScopeToDraw,
  mapSettingsReady,
  mapSettingsSaveErrorToast,
  searchesMineOnly,
} from "../_lib/mapScope";
import { CategoryChipEditor } from "./CategoryChipEditor";
import { CollectionPanel } from "./CollectionPanel";
import { activeFilterCount, MapFilterSheet } from "./MapFilterSheet";
import { MyMapView } from "./MyMapView";
import { PlaceSearchResults } from "./PlaceSearchResults";
import { SavedListView } from "./SavedListView";
import { ViewSpeedDial } from "./ViewSpeedDial";

/**
 * 내 지도: 일반 지도처럼 주변 장소가 보이고, 내가 저장한 곳은 초록 핀으로 따로 표시합니다.
 * 검색은 기본이 일반 장소 검색이고, 지도 표시 범위가 ‘내 장소만’(#300)이면 저장한 장소 안에서만 찾습니다.
 * 지도를 넓게 쓰도록 상단은 3줄(제목 / 검색 + 필터 / 컬렉션)로 두고, 카테고리는 필터 패널에 있습니다.
 * 목록 보기는 저장한 장소 관리(컬렉션 · 방문 상태 · 삭제)입니다.
 */
export function MyMapScreen() {
  const params = useSearchParams();
  const router = useRouter();
  const pathname = usePathname();
  const toast = useToast();

  useEffect(() => {
    if (sessionStorage.getItem("pickong:place-reported") !== "1") return;
    // 지도로 이동하는 동안 화면이 한 번 더 마운트되어도 안내가 남도록, 주소 정리가 끝난 뒤에 띄웁니다.
    const id = window.setTimeout(() => {
      sessionStorage.removeItem("pickong:place-reported");
      toast({
        message: "장소 제보가 접수되었습니다.",
        detail: "관리자 검토 후 승인되면 지도에 표시됩니다.",
      });
    }, 600);
    return () => window.clearTimeout(id);
  }, [toast]);
  const view = params.get("view") === "list" ? "list" : "map";
  const [filter, setFilter] = useState<SavedPlaceFilter>(() => ({
    ...EMPTY_FILTER,
    collectionId: params.get("collection") ?? "ALL",
  }));
  const { data: saved, isPending, isError, error, refetch } = useSavedPlaces();
  const { data: collections = [] } = useMyCollections();
  // 컬렉션을 고르면 표시 범위와 관계없이 그 컬렉션 장소만 그립니다 (#571)
  const collectionSelected = isCollectionSelected(filter.collectionId);
  const { data: chipCategories = FILTER_CATEGORIES } = useMapCategories();
  const [editingChips, setEditingChips] = useState(false);
  const [filterOpen, setFilterOpen] = useState(false);
  /** 컬렉션 펼침 패널 (#576) */
  const [collectionsOpen, setCollectionsOpen] = useState(false);
  const [query, setQuery] = useState("");
  // 지도 표시 범위 (#300, 계정에 저장). 예전 ‘저장한 곳만 보기’는 MINE_ONLY가 대신합니다
  const mapSettingsQuery = useMapSettings();
  const { data: mapSettings, isError: mapSettingsFailed } = mapSettingsQuery;
  // 저장한 표시 범위를 받기 전에는 게시물 · SYSTEM 층 조회와 전체 검색을 미룹니다(‘내 장소만’ 회원에게 기본값으로 요청이 나가지 않게)
  const settingsReady = mapSettingsReady(mapSettingsQuery);
  const saveMapSettings = useSaveMapSettings();
  const scope = mapSettings?.mapScope ?? DEFAULT_MAP_SCOPE;
  // 불러오지 못하면 기본값으로 그리므로(‘내 장소만’을 저장한 회원도) 그 사실을 알립니다
  useEffect(() => {
    if (mapSettingsFailed) toast(MAP_SETTINGS_LOAD_ERROR);
  }, [mapSettingsFailed, toast]);
  const savedOnly = searchesMineOnly(scope);
  /** 일반 검색에서 고른 장소 (지도를 그곳으로 옮김) */
  const [picked, setPicked] = useState<Place | null>(null);
  const searchingAll = settingsReady && !savedOnly && query.trim().length > 0 && !picked;
  const filterCount = activeFilterCount({ scope, category: filter.category });

  // 검색어는 ‘내 장소만’일 때만 저장 장소 필터에 씁니다.
  // 일반 검색 중에는 검색어가 바뀌어도 필터 결과(지도에 넘기는 배열)가 그대로여야 지도가 다시 그리지 않습니다(#436).
  const filterQuery = savedOnly ? query : "";
  const effective = useMemo(() => ({ ...filter, query: filterQuery }), [filter, filterQuery]);
  const filtered = useMemo(() => filterSavedPlaces(saved ?? [], effective), [saved, effective]);
  const savedOnMap = useMemo(() => withPickedPlace(filtered, saved ?? [], picked?.id ?? null), [filtered, saved, picked]);
  const savedPlaceIds = useMemo(() => new Set((saved ?? []).map((s) => s.place.id)), [saved]);
  const set = (patch: Partial<SavedPlaceFilter>) => setFilter((f) => ({ ...f, ...patch }));
  // 칩 줄(CollectionChips)이 검색어 입력마다 다시 그리지 않도록 고정합니다.
  const selectCollection = useCallback((collectionId: string) => setFilter((f) => ({ ...f, collectionId })), []);
  const setView = (v: "map" | "list") => router.replace(v === "list" ? `${pathname}?view=list` : pathname, { scroll: false });

  return (
    <div>
      {/* 지도 우선형 상단 3줄: 제목 + 컬렉션 링크 / 검색 + 필터 / 컬렉션 칩 + 보기 메뉴(목록·지도 전환 · 컬렉션 펼치기, #576) */}
      <header className="sticky top-0 z-30 bg-bg">
        <PageHeader
          compact
          label="My Map"
          title="내 지도"
          right={
            <Link href={routes.collections()} className="inline-flex h-9 items-center gap-1.5 rounded-full px-2 text-[14px] font-bold text-primary-deep active:bg-accent-soft">
              <Folder size={17} strokeWidth={1.9} /> 컬렉션
            </Link>
          }
        />
        <div className="flex items-center gap-2 px-5 pt-2.5">
          <div className="min-w-0 flex-1">
            <SearchInput
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setPicked(null);
              }}
              placeholder={savedOnly ? "저장한 장소 검색" : "장소 · 지역 검색"}
              aria-label={savedOnly ? "저장한 장소 검색" : "장소 검색"}
            />
          </div>
          <button
            type="button"
            onClick={() => setFilterOpen(true)}
            aria-haspopup="dialog"
            aria-label={filterCount ? `필터, ${filterCount}개 적용 중` : "필터"}
            className={cn(
              "inline-flex h-[46px] shrink-0 items-center gap-1.5 rounded-[13px] px-3.5 text-[14px] font-bold",
              filterCount ? "bg-accent-soft text-primary-deep" : "bg-fill text-ink",
            )}
          >
            <SlidersHorizontal size={17} />
            필터{filterCount > 0 && <span className="tabular-nums">{filterCount}</span>}
          </button>
        </div>
        <div className="flex items-center gap-2 py-2.5 pr-3 pl-5">
          <CollectionChips collections={collections} selectedId={filter.collectionId} total={saved?.length} onSelect={selectCollection} />
          <ViewSpeedDial
            view={view}
            onToggleView={() => setView(view === "map" ? "list" : "map")}
            onOpenCollections={() => setCollectionsOpen(true)}
          />
        </div>
        <CollectionPanel
          open={collectionsOpen}
          onClose={() => setCollectionsOpen(false)}
          collections={collections}
          selectedId={filter.collectionId}
          total={saved?.length}
          onSelect={selectCollection}
        />
      </header>

      {/*
        일반 검색 결과는 지도 · 목록을 없애지 않고 그 위에 덮습니다(#436).
        지도를 없애면 네이버 지도 마커를 하나씩 떼는 정리가 입력 이벤트 안에서 돌아 첫 글자가 1초 넘게 늦게 보이고,
        검색어를 지우면 지도를 다시 만듭니다. display:none으로 숨기지 않는 것은 지도 크기가 0이 되어 범위가 바뀌고 재조회가 나가지 않게 하려는 것입니다.
        덮개는 absolute가 아니라 grid의 같은 칸에 겹쳐 둡니다(#488). absolute면 결과 길이가 이 화면 높이에 들어가지 않아,
        지도 높이만큼 내리면 sticky 헤더가 화면이 끝난 줄 알고 함께 밀려 올라갑니다.
      */}
      <div className="grid grid-cols-1">
        <div
          className="relative z-0 col-start-1 row-start-1 self-start"
          inert={searchingAll || collectionsOpen}
          aria-hidden={searchingAll || collectionsOpen || undefined}
        >
          {isPending ? (
            <Skeleton className="h-[calc(100dvh-250px)] rounded-none" />
          ) : isError ? (
            <ErrorState message={errorMessage(error)} onRetry={() => refetch()} />
          ) : view === "map" ? (
            <MyMapView saved={savedOnMap} savedPlaceIds={savedPlaceIds} category={filter.category} focus={picked} scope={mapScopeToDraw(scope, collectionSelected)} settingsReady={settingsReady} />
          ) : (
            <SavedListView saved={filtered} total={saved.length} filter={effective} onFilter={set} />
          )}
        </div>
        {searchingAll && (
          <div className="relative z-10 col-start-1 row-start-1 bg-bg">
            <PlaceSearchResults
              query={query}
              savedPlaceIds={savedPlaceIds}
              onPick={(place) => {
                setPicked(place);
                if (view === "list") setView("map");
              }}
            />
          </div>
        )}
      </div>

      <MapFilterSheet
        open={filterOpen}
        onClose={() => setFilterOpen(false)}
        value={{ scope, category: filter.category }}
        onChange={(patch) => {
          if (patch.scope !== undefined && patch.scope !== scope) {
            saveMapSettings.mutate(
              { mapScope: patch.scope },
              { onError: (saveError) => toast(mapSettingsSaveErrorToast(errorMessage(saveError))) },
            );
            setPicked(null);
          }
          if (patch.category !== undefined) set({ category: patch.category });
        }}
        categories={chipCategories}
        onEditCategories={() => {
          setFilterOpen(false);
          setEditingChips(true);
        }}
      />
      <CategoryChipEditor
        open={editingChips}
        onClose={() => setEditingChips(false)}
        current={chipCategories}
        onSaved={(categories: PlaceCategory[]) => {
          // 보고 있던 카테고리를 숨겼으면 전체로
          if (filter.category !== "ALL" && !categories.includes(filter.category)) set({ category: "ALL" });
        }}
      />
    </div>
  );
}
