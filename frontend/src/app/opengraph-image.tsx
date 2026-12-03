import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { ImageResponse } from "next/og";

// 카톡·슬랙 등에 링크를 붙였을 때 뜨는 미리보기 이미지. 빌드할 때 한 번 그려서 PNG로 둔다.
export const alt = "착착 — 친구들 의견을 먼저 모으고, 갈리는 것만 같이 정하는 여행 계획";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

const PINK = "#c8264e";

export default async function Image() {
  const root = process.cwd();
  const [icon, regular, bold] = await Promise.all([
    readFile(join(root, "src/app/icon.svg"), "utf8"),
    readFile(join(root, "src/assets/fonts/pretendard-og-400.woff")),
    readFile(join(root, "src/assets/fonts/pretendard-og-700.woff")),
  ]);
  const iconSrc = `data:image/svg+xml;base64,${Buffer.from(icon).toString("base64")}`;

  return new ImageResponse(
    (
      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          alignItems: "center",
          gap: 72,
          padding: "0 108px",
          background: PINK,
          color: "#fff",
          fontFamily: "Pretendard",
        }}
      >
        {/* 앱 아이콘도 분홍이라 바탕에 묻히지 않게 흰 테두리를 두른다 */}
        <img
          src={iconSrc}
          width={288}
          height={288}
          alt=""
          style={{
            borderRadius: 63,
            boxShadow: "0 0 0 13px #fff, 0 19px 36px rgba(60,0,15,.35)",
          }}
        />
        <div style={{ display: "flex", flexDirection: "column" }}>
          <div style={{ fontSize: 132, fontWeight: 700, lineHeight: 1, letterSpacing: "-0.03em" }}>착착</div>
          <div
            style={{
              display: "flex",
              flexDirection: "column",
              marginTop: 34,
              fontSize: 44,
              fontWeight: 400,
              lineHeight: 1.38,
              opacity: 0.93,
            }}
          >
            <span>친구들 의견을 먼저 모으고,</span>
            <span>갈리는 것만 같이 정하는 여행 계획</span>
          </div>
        </div>
      </div>
    ),
    {
      ...size,
      fonts: [
        { name: "Pretendard", data: regular, weight: 400, style: "normal" },
        { name: "Pretendard", data: bold, weight: 700, style: "normal" },
      ],
    },
  );
}
