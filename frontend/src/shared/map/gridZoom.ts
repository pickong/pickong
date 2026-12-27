import { shouldUseNaverGl } from "./naver/config";

/**
 * 장소를 묶는 격자에 쓰는 정수 줌. 512px 타일(네이버 GL 지도) 기준으로 맞춥니다.
 * 래스터 지도는 타일이 256px라 같은 축척의 줌 숫자가 GL보다 1 큽니다.
 */
export const mapGridZoom = (zoom: number): number => Math.round(shouldUseNaverGl() ? zoom : zoom - 1);

/** 이 줌에서 1px에 해당하는 경도(도). 위도는 메르카토르로 펼친 값에 같은 식을 씁니다. */
export const mapDegreesPerPixel = (zoom: number): number => 360 / (shouldUseNaverGl() ? 512 : 256) / 2 ** zoom;
