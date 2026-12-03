pretendard-og-400.woff, pretendard-og-700.woff — Pretendard (https://github.com/orioncactus/pretendard), SIL Open Font License 1.1

링크 미리보기 이미지(`src/app/opengraph-image.tsx`)를 그릴 때만 쓴다. 이미지 그리는 도구가 woff2와 가변 글꼴을 못 읽어서,
`public/fonts/PretendardVariable.woff2`를 굵기 400·700으로 고정하고 이미지에 들어가는 글자만 남겨 woff로 바꿨다.
미리보기 문구를 바꾸면 새 글자가 빠져 보일 수 있으니 이 파일도 다시 만든다.

    fonttools varLib.instancer public/fonts/PretendardVariable.woff2 wght=700 -o pre-700.ttf
    pyftsubset pre-700.ttf --text="착착친구들 의견을 먼저 모으고, 갈리는 것만 같이 정하는 여행 계획" --flavor=woff --layout-features='*' --output-file=src/assets/fonts/pretendard-og-700.woff
