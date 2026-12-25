import { shouldUseNaverGl } from "./naver/config";

/**
 * 장소를 묶는 격자에 쓰는 정수 줌. 512px 타일(네이버 GL 지도) 기준으로 맞춥니다.
 * 래스터 지도는 타일이 256px라 같은 축척의 줌 숫자가 GL보다 1 큽니다.
 */
export const mapGridZoom = (zoom: number): number => Math.round(shouldUseNaverGl() ? zoom : zoom - 1);
