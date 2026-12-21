package com.pickong.place.adapter.in.web.response;

import com.pickong.common.domain.GeoPoint;

/** 고른 주소의 위치 ({@code GET /addresses/{addressId}/location}, common 5.31, #629). 건물 기준 WGS84 */
public record AddressLocationResponse(double lat, double lng) {

    public static AddressLocationResponse from(GeoPoint point) {
        return new AddressLocationResponse(point.latitude(), point.longitude());
    }
}
