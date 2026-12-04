import type { Metadata, Viewport } from "next";
import "./globals.css";

const description = "친구들 의견을 먼저 모으고, 갈리는 것만 같이 정하는 여행 계획";

export const metadata: Metadata = {
  // 미리보기 이미지 주소를 https://chakchak.world/... 전체 주소로 적기 위한 기준
  metadataBase: new URL("https://chakchak.world"),
  title: "착착",
  description,
  // 이미지는 같은 폴더의 opengraph-image.tsx가 만들고 Next가 og:image로 붙인다
  openGraph: {
    type: "website",
    siteName: "착착",
    title: "착착",
    description,
    locale: "ko_KR",
  },
  twitter: { card: "summary_large_image" },
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  viewportFit: "cover",
};

// 그리기 전에 저장해 둔 화이트/블랙을 적용해서 화면이 번쩍이지 않게 한다
const themeScript = `try{var t=localStorage.getItem("theme");if(t)document.documentElement.dataset.theme=t}catch(e){}`;

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="ko" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: themeScript }} />
      </head>
      <body>{children}</body>
    </html>
  );
}
