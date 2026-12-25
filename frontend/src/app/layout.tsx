import type { Metadata, Viewport } from "next";
import { IBM_Plex_Sans_KR, Inter, Noto_Sans_KR } from "next/font/google";
import { SplashScreen } from "./_components/splash/SplashScreen";
import "./globals.css";
import { IOS_VIEWPORT_SCRIPT } from "./iosViewport";
import { Providers } from "./providers";

const noto = Noto_Sans_KR({
  variable: "--font-noto",
  // 900: ‘찜콩’ 워드마크
  weight: ["400", "500", "700", "900"],
  subsets: ["latin"],
  display: "swap",
});

/**
 * 지도 이름표(NaverMapView의 symbolElement)의 600 굵기. 위 앱 글꼴에는 600이 없어 700으로 그려집니다.
 * 앱 글꼴에 600을 더하면 다른 화면의 font-semibold 글씨가 얇아지므로 따로 둡니다.
 * 굵기를 둘 이상 적어야 앱 글꼴과 같은 가변 글꼴 파일을 받습니다(600만 적으면 별도 파일). 700은 쓰지 않습니다.
 */
const mapLabel = Noto_Sans_KR({
  variable: "--font-map-label",
  weight: ["600", "700"],
  subsets: ["latin"],
  display: "swap",
  preload: false,
});

/** 기능 제목(내 지도 · 메시지 등) */
const plex = IBM_Plex_Sans_KR({
  variable: "--font-plex",
  weight: ["500"],
  subsets: ["latin"],
  display: "swap",
});

/** 영문 라벨(MY MAP 등) · 아이디 */
const inter = Inter({
  variable: "--font-inter",
  weight: ["600"],
  subsets: ["latin"],
  display: "swap",
});

export const metadata: Metadata = {
  title: { default: "찜콩 Pickong", template: "%s · 찜콩" },
  description: "당신의 마침표. 누군가의 \"따옴표\"가 됩니다 — 사진으로 발견하고, 내 지도에 저장하고, 하루를 계획하는 소셜 지도",
  // 홈 화면에 추가하면 앱처럼 열림 (iOS 웹 푸시는 이때만 받을 수 있음, #383). 매니페스트는 app/manifest.ts
  appleWebApp: { capable: true, title: "찜콩", statusBarStyle: "default" },
};

// maximumScale은 넣지 않음: 안드로이드에서 핀치 확대까지 막힘. iOS에만 붙이는 건 iosViewport.ts (#607)
export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  viewportFit: "cover",
  themeColor: "#ffffff",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    // suppressHydrationWarning: 스플래시 인라인 스크립트가 하이드레이션 전에 data-splash를 붙입니다
    <html lang="ko" className={`${noto.variable} ${plex.variable} ${inter.variable} ${mapLabel.variable} antialiased`} suppressHydrationWarning>
      <body className="bg-fill">
        {/* iOS에서만 입력칸 자동 확대를 막음 (#607). 서버 컴포넌트라 서버 HTML에서 한 번만 실행됩니다 */}
        <script dangerouslySetInnerHTML={{ __html: IOS_VIEWPORT_SCRIPT }} />
        {/* 첫 진입 스플래시: 페이지보다 먼저 그려져야 기존 화면이 비치지 않습니다 */}
        <SplashScreen />
        <Providers>
          {/* 모바일 콘텐츠 열: 360~480px은 가로폭에 맞추고, 데스크톱에서는 가운데 배치. 관리자 화면(data-admin)은 전체 폭 */}
          <div className="relative mx-auto min-h-dvh w-full max-w-[480px] bg-bg min-[481px]:shadow-[0_0_0_1px_var(--color-line)] has-[[data-admin]]:max-w-none has-[[data-admin]]:shadow-none!">
            {children}
          </div>
        </Providers>
      </body>
    </html>
  );
}
