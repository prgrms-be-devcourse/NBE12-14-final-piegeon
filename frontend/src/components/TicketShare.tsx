"use client";

import { useEffect, useRef, useState, type RefObject } from "react";

type Format = "png" | "pdf";

/** 캡처에서 뺄 요소. 공유 버튼과 사진 출처 링크는 화면에서만 쓴다 */
const SKIP_CLASSES = ["pt-share", "pt-credit"];

/** 포스터를 PNG로 그린다. 화면 폭 그대로 두 배 해상도로 찍어 휴대폰에서 확대해도 글자가 깨지지 않게 하고, 바탕은 비워 둥근 모서리를 살린다 */
async function renderPng(node: HTMLElement): Promise<string> {
  const { toPng } = await import("html-to-image");
  const options = {
    pixelRatio: 2,
    filter: (el: HTMLElement) => !(el.classList && SKIP_CLASSES.some((c) => el.classList.contains(c))),
  };
  // 첫 호출에서 사진과 글꼴이 늦게 들어가 빠지는 경우가 있어, 한 번 그려 캐시에 올린 뒤 다시 그린다
  await toPng(node, options);
  return toPng(node, options);
}

/**
 * PNG를 흰 바탕 JPEG로 바꾼다. PDF에 PNG를 그대로 넣으면 압축이 안 돼 수 MB가 된다.
 * html-to-image의 backgroundColor는 포스터 자체 바탕까지 덮어써서 쓰지 않고, 캔버스에 흰 바탕을 깔고 옮겨 그린다
 */
async function pngToJpeg(png: string): Promise<string> {
  const img = new Image();
  img.src = png;
  await img.decode();
  const canvas = document.createElement("canvas");
  canvas.width = img.naturalWidth;
  canvas.height = img.naturalHeight;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("canvas");
  ctx.fillStyle = "#ffffff";
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(img, 0, 0);
  return canvas.toDataURL("image/jpeg", 0.92);
}

/** 이미지 한 장을 같은 비율의 한 쪽짜리 PDF로 감싼다. 티켓이 길어도 잘리지 않게 종이 크기를 이미지에 맞춘다 */
async function toPdf(jpeg: string, width: number, height: number): Promise<Blob> {
  const { jsPDF } = await import("jspdf");
  const pdf = new jsPDF({ orientation: "portrait", unit: "px", format: [width, height], hotfixes: ["px_scaling"] });
  pdf.addImage(jpeg, "JPEG", 0, 0, width, height);
  return pdf.output("blob");
}

function download(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** 휴대폰처럼 파일 공유 창을 띄울 수 있으면 공유하고, 아니면 내려받는다. 컴퓨터에서는 공유 창보다 저장이 쓰기 편해 늘 내려받는다 */
async function shareOrDownload(file: File): Promise<"shared" | "downloaded" | "cancelled"> {
  const touch = window.matchMedia("(pointer: coarse)").matches;
  if (touch && navigator.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ files: [file], title: file.name });
      return "shared";
    } catch (e) {
      if (e instanceof DOMException && e.name === "AbortError") return "cancelled";
      // 공유 창을 못 띄우면 내려받기로 넘어간다
    }
  }
  download(file, file.name);
  return "downloaded";
}

/**
 * 여행 티켓의 공유 버튼. 여행 이름과 같은 줄 오른쪽에 있다. 누르면 이미지(PNG)와 PDF 중에 고른다.
 * 화면에 보이는 포스터를 그대로 찍으므로 일정이 바뀌면 다음 공유부터 바뀐 내용이 담긴다
 *
 * @param target 찍을 포스터
 * @param filename 확장자를 뺀 파일 이름
 */
export function TicketShare({ target, filename }: { target: RefObject<HTMLElement | null>; filename: string }) {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState<Format | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const boxRef = useRef<HTMLDivElement>(null);
  // 메뉴를 여는 순간 미리 그려 둔 이미지. 아이폰 Safari는 누른 뒤 공유 창을 띄우기까지 오래 걸리면 공유를 막아서,
  // 항목을 누른 뒤에는 파일만 만들고 바로 공유 창을 띄우게 한다. 메뉴를 다시 열면 그때 화면으로 새로 그린다
  const prepared = useRef<Promise<string | null> | null>(null);

  // 저장했다는 안내는 잠깐 보였다가 사라진다
  useEffect(() => {
    if (!message) return;
    const t = setTimeout(() => setMessage(null), 3000);
    return () => clearTimeout(t);
  }, [message]);

  // 메뉴 밖을 누르거나 Esc를 누르면 닫는다
  useEffect(() => {
    if (!open) return;
    const onDown = (e: PointerEvent) => {
      if (!boxRef.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("pointerdown", onDown);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onDown);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  async function run(format: Format) {
    const node = target.current;
    if (!node) return;
    setBusy(format);
    setMessage(null);
    try {
      const png = (await prepared.current) ?? (await renderPng(node));
      const blob =
        format === "png"
          ? await (await fetch(png)).blob()
          : await toPdf(await pngToJpeg(png), node.offsetWidth, node.offsetHeight);
      const file = new File([blob], `${filename}.${format}`, { type: format === "png" ? "image/png" : "application/pdf" });
      const result = await shareOrDownload(file);
      if (result === "downloaded") setMessage(format === "png" ? "이미지를 저장했어요" : "PDF를 저장했어요");
      setOpen(false);
    } catch {
      setMessage("파일을 만들지 못했어요. 잠시 뒤에 다시 시도해 주세요");
    } finally {
      setBusy(null);
    }
  }

  return (
    <div className="pt-share" ref={boxRef}>
      <button
        type="button"
        className="pt-share-btn"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => {
          const node = target.current;
          if (!open && node) prepared.current = renderPng(node).catch(() => null);
          setOpen(!open);
          setMessage(null);
        }}
      >
        <svg aria-hidden="true" width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
          <path d="M12 3v12" />
          <path d="m7 8 5-5 5 5" />
          <path d="M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6" />
        </svg>
        공유
      </button>
      {open && (
        <div className="pt-share-menu" role="menu" aria-label="티켓 공유">
          <button type="button" role="menuitem" disabled={busy !== null} onClick={() => void run("png")}>
            {busy === "png" ? "만드는 중…" : "이미지로 공유"}
            <small>PNG</small>
          </button>
          <button type="button" role="menuitem" disabled={busy !== null} onClick={() => void run("pdf")}>
            {busy === "pdf" ? "만드는 중…" : "PDF로 공유"}
            <small>PDF</small>
          </button>
        </div>
      )}
      <span className="sr-only" aria-live="polite">
        {message}
      </span>
      {message && !open && <span className="pt-share-msg">{message}</span>}
    </div>
  );
}
