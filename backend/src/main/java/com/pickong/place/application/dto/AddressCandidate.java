package com.pickong.place.application.dto;

/**
 * 주소 검색 결과 한 건 (#629). 사용자가 목록에서 고르면 {@code id}로 좌표를 받습니다.
 *
 * @param id           좌표를 받을 때 넘기는 주소 id. 화면은 내용을 해석하지 않습니다
 * @param roadAddress  도로명주소 (참고항목 제외, 예: "서울특별시 성동구 왕십리로 83-21")
 * @param jibunAddress 지번주소
 * @param buildingName 건물 이름. 없으면 null
 * @param zipCode      우편번호
 */
public record AddressCandidate(String id, String roadAddress, String jibunAddress, String buildingName, String zipCode) {
}
