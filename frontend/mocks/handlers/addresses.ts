import { HttpError, type Route } from "../router.ts";

/**
 * 주소로 위치 찾기 mock (#629, common 5.31). 백엔드는 행정안전부 도로명주소 API를 부르고, mock은 몇 곳만 들고 있습니다.
 * 검색어 정리(특수문자 · 2자 미만)와 오류 코드는 백엔드와 같습니다.
 */
interface AddressRow {
  id: string;
  roadAddress: string;
  jibunAddress: string;
  buildingName: string | null;
  zipCode: string;
  lat: number;
  lng: number;
}

const ADDRESSES: AddressRow[] = [
  { id: "1120011400-112003005011-0-83-21", roadAddress: "서울특별시 성동구 왕십리로 83-21", jibunAddress: "서울특별시 성동구 성수동1가 685-700 아크로 서울포레스트", buildingName: "아크로 서울포레스트", zipCode: "04769", lat: 37.5446, lng: 127.0441 },
  { id: "1120011400-112003005012-0-17-0", roadAddress: "서울특별시 성동구 서울숲2길 17", jibunAddress: "서울특별시 성동구 성수동1가 668-80", buildingName: null, zipCode: "04765", lat: 37.5478, lng: 127.0423 },
  { id: "1120011400-112003005012-0-38-0", roadAddress: "서울특별시 성동구 서울숲2길 38", jibunAddress: "서울특별시 성동구 성수동1가 668-33 서울숲빌라", buildingName: "서울숲빌라", zipCode: "04765", lat: 37.5487, lng: 127.0418 },
  { id: "1120011500-112003100001-0-115-0", roadAddress: "서울특별시 성동구 연무장길 115", jibunAddress: "서울특별시 성동구 성수동2가 315-49", buildingName: null, zipCode: "04782", lat: 37.5424, lng: 127.0571 },
  { id: "1114010300-111403005001-0-110-0", roadAddress: "서울특별시 중구 세종대로 110", jibunAddress: "서울특별시 중구 태평로1가 31 서울특별시청", buildingName: "서울특별시청", zipCode: "04524", lat: 37.5663, lng: 126.9779 },
  /** 위치가 하나로 정해지지 않는 주소 (404 확인용) */
  { id: "1120011500-112003100001-0-999-0", roadAddress: "서울특별시 성동구 연무장길 999", jibunAddress: "서울특별시 성동구 성수동2가 999", buildingName: null, zipCode: "04782", lat: NaN, lng: NaN },
];

const LIMIT = 10;
/** 시도 이름만 넣으면 행정안전부 API가 거절합니다(E0006) */
const SIDO_ONLY = /^(서울|서울시|서울특별시|부산|대구|인천|광주|대전|울산|세종|경기|경기도|강원|충북|충남|전북|전남|경북|경남|제주)$/;

const compact = (value: string) => value.replace(/\s+/g, "");

export const addressRoutes: Route[] = [
  {
    method: "GET",
    path: "/api/v1/addresses/search",
    delay: 250,
    handler: ({ query }) => {
      const keyword = (query.get("q") ?? "").replace(/[%=<>[\]]/g, " ").replace(/\s+/g, " ").trim();
      if (keyword.length < 2) return { addresses: [], totalCount: 0 };
      if (SIDO_ONLY.test(keyword)) {
        throw new HttpError(400, "ADDRESS_QUERY_TOO_BROAD", "주소를 조금 더 자세히 입력해 주세요.");
      }
      const words = keyword.split(" ").map(compact);
      const matched = ADDRESSES.filter((row) => {
        const text = compact(`${row.roadAddress} ${row.jibunAddress} ${row.buildingName ?? ""}`);
        return words.every((word) => text.includes(word));
      });
      return {
        addresses: matched.slice(0, LIMIT).map(({ id, roadAddress, jibunAddress, buildingName, zipCode }) => ({
          id,
          roadAddress,
          jibunAddress,
          buildingName,
          zipCode,
        })),
        totalCount: matched.length,
      };
    },
  },
  {
    method: "GET",
    path: "/api/v1/addresses/:addressId/location",
    delay: 300,
    handler: ({ params }) => {
      const row = ADDRESSES.find((address) => address.id === params.addressId);
      if (!row || !Number.isFinite(row.lat) || !Number.isFinite(row.lng)) {
        throw new HttpError(404, "ADDRESS_LOCATION_NOT_FOUND", "이 주소의 위치를 찾지 못했어요. 지도를 움직여 위치를 맞춰 주세요.");
      }
      return { lat: row.lat, lng: row.lng };
    },
  },
];
