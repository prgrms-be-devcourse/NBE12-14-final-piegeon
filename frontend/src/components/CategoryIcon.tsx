import type { PlaceCategory } from "@/lib/types";

// 장소 종류를 나타내는 선 아이콘. 바탕 칸 없이 분홍 선만 쓴다(.cat)
const PATHS: Record<PlaceCategory | "ETC", string[]> = {
  FOOD: ["M4 3v7a2 2 0 0 0 2 2h2a2 2 0 0 0 2-2V3", "M7 3v18", "M20 15V3a4 4 0 0 0-4 4v6a2 2 0 0 0 2 2h2zm0 0v6"],
  NATURE: ["M8 4 2 20h20L15 9l-3 5z", "M6 13l2-2 2 2", "M17 4.5a1.5 1.5 0 1 0 0 .01"],
  ACTIVITY: ["M3 9a3 3 0 0 0 0 6v3a1 1 0 0 0 1 1h16a1 1 0 0 0 1-1v-3a3 3 0 0 1 0-6V6a1 1 0 0 0-1-1H4a1 1 0 0 0-1 1z", "M14 5v2M14 11v2M14 17v2"],
  SHOPPING: ["M6 7h12l1.5 14h-15z", "M9 10V6a3 3 0 0 1 6 0v4"],
  CULTURE: ["M3 21h18", "M5 18V10M9.5 18V10M14.5 18V10M19 18V10", "M3 10h18L12 3z"],
  // 종류를 모르는 곳은 지도 핀
  ETC: ["M12 22s-7.5-6.3-7.5-12a7.5 7.5 0 0 1 15 0c0 5.7-7.5 12-7.5 12z", "M14.5 10a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z"],
};

/** 장소 종류 아이콘. 꾸밈이라 스크린 리더에는 읽히지 않는다 */
export function CategoryIcon({ category }: { category: PlaceCategory | null | undefined }) {
  return (
    <span className="cat" aria-hidden="true">
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round">
        {PATHS[category ?? "ETC"].map((d) => (
          <path key={d} d={d} />
        ))}
      </svg>
    </span>
  );
}
