/**
 * 착착 아이콘(분홍 판 위 기울어진 티켓). 위 막대·왼쪽 메뉴에서 "착착" 글자 옆에 둔다.
 * 판과 체크 색은 --accent를 따라가서 화이트·블랙 테마에 맞춰 바뀐다. 모양은 app/icon.svg와 같다.
 */
export function BrandMark() {
  return (
    <svg className="brand-mark" viewBox="0 0 1024 1024" aria-hidden="true" focusable="false">
      <rect className="bm-tile" width="1024" height="1024" rx="225" />
      <g transform="translate(512 512) rotate(-11.64)">
        <rect className="bm-ticket" x="-330" y="-185.5" width="660" height="371" rx="68" />
        {/* 티켓 위아래 홈: 판과 같은 색 원을 덮어 파인 것처럼 보이게 한다 */}
        <circle className="bm-tile" cx="122" cy="-185.5" r="46" />
        <circle className="bm-tile" cx="122" cy="185.5" r="46" />
        <path className="bm-soft" strokeWidth="16" d="M121-107v33M121-46v33M121 15v33M121 76v33" />
        <path className="bm-soft" strokeWidth="30" d="M182-53h77M182 47h57" />
        <path className="bm-check" d="M-204-3l75 64L0-76" />
      </g>
    </svg>
  );
}
