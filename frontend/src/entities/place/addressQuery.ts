/** 행정안전부 도로명주소 API가 받지 않는 특수문자. 백엔드 AddressSearchService와 같습니다 (#629) */
const FORBIDDEN = /[%=<>[\]]/g;

/** 주소 검색어 최소 길이 (API가 2자 미만을 거절) */
export const ADDRESS_QUERY_MIN_LENGTH = 2;

/**
 * 주소 검색어를 서버와 같은 규칙으로 정리합니다: 쓸 수 없는 특수문자를 공백으로 바꾸고, 공백을 하나로 줄이고, 앞뒤 공백을 뺍니다.
 * 정리한 값이 2자 미만이면 null (요청하지 않음).
 */
export function addressSearchKeyword(query: string): string | null {
  const keyword = query.replace(FORBIDDEN, " ").replace(/\s+/g, " ").trim();
  return keyword.length >= ADDRESS_QUERY_MIN_LENGTH ? keyword : null;
}
