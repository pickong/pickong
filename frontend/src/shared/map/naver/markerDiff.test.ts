import { Coffee, Utensils } from "lucide-react";
import { describe, expect, it } from "vitest";
import type { MapMarker } from "../types";
import { diffMarkers, MAX_PINS_WITH_TITLE, markerIconKey, planMarkers, type MarkerPlan } from "./markerDiff";

const poi = (id: string, lat = 37.5): MapMarker => ({ id, position: { lat, lng: 127 }, title: id, tone: "poi" });
const place = (id: string, colorToken = "--color-pin-brown", icon = Coffee): MapMarker => ({
  id, position: { lat: 37.5, lng: 127 }, title: id, tone: "place", appearance: { colorToken, icon },
});
const pin = (id: string): MapMarker => ({ id, position: { lat: 37.5, lng: 127 }, title: id, tone: "primary" });

const drawn = (plans: MarkerPlan[]) => new Map(plans.map((p) => [p.key, { signature: p.signature }]));
const ids = (plans: MarkerPlan[]) => plans.map((p) => p.marker.id);
const diff = (before: MarkerPlan[], after: MarkerPlan[]) => {
  const { remove, add } = diffMarkers(drawn(before), after);
  return { remove: before.filter((p) => remove.includes(p.key)).map((p) => p.marker.id), add: ids(add) };
};

describe("planMarkers", () => {
  it("일반 장소는 선택했을 때만 이름표를 보여 준다", () => {
    const [a, b] = planMarkers([poi("a"), poi("b")], "b");
    expect([a.showTitle, b.showTitle]).toEqual([false, true]);
  });

  it("핀이 기준 개수 이하면 모두 이름표를 보여 준다", () => {
    const pins = Array.from({ length: MAX_PINS_WITH_TITLE }, (_, i) => pin(`p${i}`));
    expect(planMarkers(pins, null).every((p) => p.showTitle)).toBe(true);
  });

  it("핀이 기준 개수를 넘으면 선택한 핀만 이름표를 보여 준다", () => {
    const pins = Array.from({ length: MAX_PINS_WITH_TITLE + 1 }, (_, i) => pin(`p${i}`));
    expect(ids(planMarkers(pins, "p2").filter((p) => p.showTitle))).toEqual(["p2"]);
  });

  it("일반 장소는 핀 개수에 세지 않는다", () => {
    const plans = planMarkers([pin("mine"), ...Array.from({ length: 50 }, (_, i) => poi(`x${i}`))], null);
    expect(ids(plans.filter((p) => p.showTitle))).toEqual(["mine"]);
  });

  it("묶음은 핀 개수에 세지 않고 이름표도 보여 주지 않는다", () => {
    const cluster = (id: string): MapMarker => ({ id, position: { lat: 37.5, lng: 127 }, title: id, label: "9", tone: "cluster" });
    const plans = planMarkers([pin("mine"), ...Array.from({ length: 20 }, (_, i) => cluster(`c${i}`))], "c1");
    expect(ids(plans.filter((p) => p.showTitle))).toEqual(["mine"]);
  });

  it("카테고리 원은 핀 개수에 세지 않고, 선택했을 때만 이름표를 보여 준다", () => {
    const plans = planMarkers([pin("mine"), ...Array.from({ length: 20 }, (_, i) => place(`s${i}`))], "s3");
    expect(ids(plans.filter((p) => p.showTitle))).toEqual(["mine", "s3"]);
  });

  it("alwaysShowTitle이면 고르지 않은 카테고리 원도 이름표를 보여 준다", () => {
    const plans = planMarkers([{ ...place("a"), alwaysShowTitle: true }, place("b")], null);
    expect(ids(plans.filter((p) => p.showTitle))).toEqual(["a"]);
  });

  it("작은 아이콘은 핀 개수에 세지 않고, 이름표 자리가 있을 때만 이름표를 보여 준다", () => {
    const symbols = Array.from({ length: 20 }, (_, i): MapMarker => ({ ...place(`s${i}`), tone: "symbol", titleSide: i === 0 ? "left" : undefined }));
    expect(ids(planMarkers([pin("mine"), ...symbols], null).filter((p) => p.showTitle))).toEqual(["mine", "s0"]);
  });

  it("이름표 자리가 바뀐 작은 아이콘만 다시 그린다", () => {
    const symbol = (id: string, titleSide: MapMarker["titleSide"]): MapMarker => ({ ...place(id), tone: "symbol", titleSide });
    const before = planMarkers([symbol("a", "right"), symbol("b", "right")], null);
    expect(diff(before, planMarkers([symbol("a", "right"), { ...symbol("b", "right"), titleStyle: "strong" }], null))).toEqual({ remove: ["b"], add: ["b"] });
    expect(diff(before, planMarkers([symbol("a", "right"), symbol("b", "left")], null))).toEqual({ remove: ["b"], add: ["b"] });
  });

  it("이름이 없으면 선택해도 이름표를 보여 주지 않는다", () => {
    expect(planMarkers([{ id: "a", position: { lat: 37.5, lng: 127 } }], "a")[0].showTitle).toBe(false);
  });

  it("id가 같은 마커도 key가 겹치지 않는다", () => {
    const keys = planMarkers([pin("a"), pin("a")], null).map((p) => p.key);
    expect(new Set(keys).size).toBe(2);
  });
});

describe("diffMarkers", () => {
  it("내용이 같으면 배열이 새로 만들어져도 다시 그리지 않는다", () => {
    expect(diff(planMarkers([poi("a"), pin("b")], "a"), planMarkers([poi("a"), pin("b")], "a"))).toEqual({
      remove: [],
      add: [],
    });
  });

  it("처음에는 모두 그린다", () => {
    expect(diff([], planMarkers([poi("a"), poi("b")], null))).toEqual({ remove: [], add: ["a", "b"] });
  });

  it("겹치지 않는 마커만 추가하고 지운다", () => {
    const before = planMarkers([poi("a"), poi("b")], null);
    const after = planMarkers([poi("b"), poi("c")], null);
    expect(diff(before, after)).toEqual({ remove: ["a"], add: ["c"] });
  });

  it("선택이 바뀌면 이전 · 새 선택 두 개만 다시 그린다", () => {
    const list = Array.from({ length: 1000 }, (_, i) => poi(`x${i}`));
    expect(diff(planMarkers(list, "x1"), planMarkers(list, "x5"))).toEqual({
      remove: ["x1", "x5"],
      add: ["x1", "x5"],
    });
  });

  it("카테고리 색이나 아이콘이 바뀐 원만 다시 그린다", () => {
    const before = planMarkers([place("a"), place("b")], null);
    expect(diff(before, planMarkers([place("a", "--color-pin-orange"), place("b")], null))).toEqual({ remove: ["a"], add: ["a"] });
    expect(diff(before, planMarkers([place("a"), place("b", "--color-pin-brown", Utensils)], null))).toEqual({ remove: ["b"], add: ["b"] });
  });

  it("핀 색이 바뀐 핀만 다시 그린다", () => {
    const colored = (id: string, colorToken: string): MapMarker => ({ ...pin(id), pinColor: { colorToken, textColorToken: "--t" } });
    const before = planMarkers([colored("a", "--lime"), colored("b", "--lime")], null);
    expect(diff(before, planMarkers([colored("a", "--rose"), colored("b", "--lime")], null))).toEqual({ remove: ["a"], add: ["a"] });
  });

  it("모양(원 · 사각형)이나 배지가 바뀐 마커를 다시 그린다", () => {
    const square = (id: string, label?: string): MapMarker => ({ ...place(id), label, appearance: { colorToken: "--c", icon: Coffee, shape: "square" } });
    const before = planMarkers([place("a"), square("b", "3")], null);
    expect(diff(before, planMarkers([square("a"), square("b", "3")], null))).toEqual({ remove: ["a"], add: ["a"] });
    expect(diff(before, planMarkers([place("a"), square("b", "4")], null))).toEqual({ remove: ["b"], add: ["b"] });
  });

  it("아이콘 식별자는 아이콘 이름이고, 아이콘이 없으면 null", () => {
    expect(markerIconKey(place("a"))).toBe("Coffee");
    expect(markerIconKey({ ...pin("a"), icon: Utensils })).toBe("Utensils");
    expect(markerIconKey(poi("a"))).toBeNull();
    expect(markerIconKey(pin("a"))).toBeNull();
  });

  it("핀 안의 아이콘이 바뀌면 다시 그린다", () => {
    const before = planMarkers([{ ...pin("a"), icon: Coffee }], null);
    expect(diff(before, planMarkers([{ ...pin("a"), icon: Utensils }], null))).toEqual({ remove: ["a"], add: ["a"] });
    expect(diff(before, planMarkers([{ ...pin("a"), icon: Coffee }], null))).toEqual({ remove: [], add: [] });
  });

  it("위치가 바뀐 마커를 다시 그린다", () => {
    expect(diff(planMarkers([poi("a")], null), planMarkers([poi("a", 37.6)], null))).toEqual({
      remove: ["a"],
      add: ["a"],
    });
  });

  it("묶음의 개수가 바뀌면 다시 그린다", () => {
    const cluster = (label: string): MapMarker => ({ id: "c", position: { lat: 37.5, lng: 127 }, label, tone: "cluster" });
    expect(diff(planMarkers([cluster("3")], null), planMarkers([cluster("4")], null))).toEqual({ remove: ["c"], add: ["c"] });
  });

  it("빈 목록이면 모두 지운다", () => {
    expect(diff(planMarkers([poi("a"), pin("b")], null), [])).toEqual({ remove: ["a", "b"], add: [] });
  });
});
