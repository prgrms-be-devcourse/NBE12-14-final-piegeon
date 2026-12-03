"use client";

import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, api } from "./api";
import type { UserResponse } from "./types";

// 다른 사람의 변경이 왔을 때(SSE) 화면 데이터를 다시 불러오라는 신호
const REFRESH_EVENT = "chakchak:refresh";

interface RefreshDetail {
  topics?: string[];
}

// 신호가 몰릴 때 묶는 간격. 첫 신호는 바로 보내고, 이 시간 안에 온 신호는 모아 끝에 한 번 보낸다
const REFRESH_WINDOW_MS = 500;
// "all"이면 live 데이터 전부, Set이면 그 topic만
let pendingRefresh: Set<string> | "all" | null = null;
let refreshTimer: ReturnType<typeof setTimeout> | null = null;

function dispatchRefresh(topics?: string[]) {
  window.dispatchEvent(new CustomEvent<RefreshDetail>(REFRESH_EVENT, { detail: { topics } }));
}

function flushRefresh() {
  refreshTimer = null;
  if (pendingRefresh === null) return;
  const pending = pendingRefresh;
  pendingRefresh = null;
  dispatchRefresh(pending === "all" ? undefined : [...pending]);
  // 보낸 뒤에도 간격을 한 번 더 둔다. 투표가 몰리면 0.5초에 한 번씩만 다시 부른다
  refreshTimer = setTimeout(flushRefresh, REFRESH_WINDOW_MS);
}

/**
 * 화면 데이터를 다시 불러오라고 알린다.
 * 첫 신호는 바로 보내고, 그 뒤 0.5초 안에 온 신호는 topic을 합쳐 끝에 한 번만 보낸다. 투표가 몰려도 요청이 소식 수만큼 늘지 않는다.
 *
 * @param topics 없으면 live 데이터를 모두 다시 부른다. 있으면 topic이 없는 데이터와 topic이 이 안에 든 데이터만 다시 부른다
 */
export function requestRefresh(topics?: string[]) {
  if (refreshTimer === null) {
    dispatchRefresh(topics);
    refreshTimer = setTimeout(flushRefresh, REFRESH_WINDOW_MS);
    return;
  }
  if (pendingRefresh === "all" || topics === undefined) {
    pendingRefresh = "all";
    return;
  }
  pendingRefresh = new Set([...(pendingRefresh ?? []), ...topics]);
}

/**
 * live 데이터의 topic. 실시간 소식이 바뀐 데이터만 다시 부르게 한다.
 * 방 정보·안건 목록처럼 화면에 하나뿐인 것과, 카드처럼 여러 개 뜨는 것 모두 붙인다
 */
export const topics = {
  room: "room",
  agendas: "agendas",
  memo: "memo",
  schedule: "schedule",
  places: "places",
  logs: "logs",
  agenda: (agendaId: number) => `agenda:${agendaId}`,
  agendaComments: (agendaId: number) => `agenda-comments:${agendaId}`,
  placeComments: (placeId: number) => `place-comments:${placeId}`,
};

/** 방 화면 공통 데이터 전부. 카드(안건 상세, 코멘트)는 빠진다 */
export const roomTopics = [topics.room, topics.agendas, topics.memo, topics.schedule, topics.places, topics.logs];

// 여러 컴포넌트가 같은 key를 부르면 요청 하나를 나눠 쓴다. 예: 방 틀(layout)과 일정 화면이 안건 목록을 같이 부른다.
// cause는 요청을 일으킨 것이다. 화면을 처음 열 때(MOUNT)는 진행 중인 요청을 그대로 받아 쓰고,
// 신호(실시간 소식, 창으로 돌아옴)로 다시 부를 때는 같은 신호로 시작한 요청만 나눠 쓴다. 그 전 신호의 요청은 바뀌기 전 값일 수 있다
const MOUNT = Symbol("mount");
const inFlight = new Map<string, { cause: unknown; request: Promise<unknown> }>();

function fetchShared<T>(key: string, fetcher: () => Promise<T>, cause: unknown): Promise<T> {
  const existing = inFlight.get(key);
  if (existing && (cause === MOUNT || existing.cause === cause)) return existing.request as Promise<T>;
  const request = fetcher();
  const entry = { cause, request };
  inFlight.set(key, entry);
  const done = () => {
    if (inFlight.get(key) === entry) inFlight.delete(key);
  };
  request.then(done, done);
  return request;
}

export interface ApiState<T> {
  data: T | undefined;
  error: ApiError | null;
  loading: boolean;
  reload: () => Promise<void>;
  setData: (next: T) => void;
}

/**
 * fetcher를 불러 결과를 들고 있는다. key가 바뀌면 다시 부르고, null이면 부르지 않는다.
 * live가 켜져 있으면 실시간 신호와 창으로 돌아왔을 때도 다시 부른다. topic을 주면 그 topic을 가리킨 신호에만 다시 부른다.
 * 로그인이 풀렸으면(401) 로그인 화면으로 보낸다.
 */
export function useApi<T>(
  key: string | null,
  fetcher: () => Promise<T>,
  options: { live?: boolean; topic?: string } = {},
): ApiState<T> {
  const [data, setData] = useState<T | undefined>(undefined);
  const [error, setError] = useState<ApiError | null>(null);
  const [loading, setLoading] = useState(key !== null);
  const fetcherRef = useRef(fetcher);
  fetcherRef.current = fetcher;
  const toLogin = useLoginRedirect();
  // 실시간 소식이 연달아 오면 요청이 겹친다. 응답은 보낸 순서대로 오지 않으므로, 가장 나중에 보낸 요청의 응답만 화면에 둔다
  const latestRequest = useRef(0);

  // cause를 넘기지 않으면(화면 코드가 직접 부를 때) 늘 새로 부른다
  const load = useCallback(async (cause: unknown = Symbol()) => {
    if (key === null) return;
    const request = ++latestRequest.current;
    try {
      const next = await fetchShared(key, fetcherRef.current, cause);
      if (request !== latestRequest.current) return;
      setData(next);
      setError(null);
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) {
        toLogin();
        return;
      }
      if (request !== latestRequest.current) return;
      setError(e instanceof ApiError ? e : new ApiError(0, "UNKNOWN", "불러오지 못했어요."));
    } finally {
      if (request === latestRequest.current) setLoading(false);
    }
  }, [key, toLogin]);
  const reload = useCallback(() => load(), [load]);

  // 응답으로 받은 값을 직접 넣을 때도, 그 전에 보낸 요청이 늦게 와서 덮어쓰지 않게 한다
  const replaceData = useCallback((next: T) => {
    latestRequest.current++;
    setData(next);
    setError(null);
    setLoading(false);
  }, []);

  useEffect(() => {
    setLoading(key !== null);
    setData(undefined);
    void load(MOUNT);
  }, [key, load]);

  useEffect(() => {
    if (!options.live || key === null) return;
    const topic = options.topic;
    // 같은 신호를 받은 컴포넌트끼리 요청을 나눠 쓰도록 이벤트 객체를 cause로 넘긴다
    const onRefresh = (e: Event) => {
      const wanted = (e as CustomEvent<RefreshDetail>).detail?.topics;
      if (wanted && topic && !wanted.includes(topic)) return;
      void load(e);
    };
    const onVisible = (e: Event) => {
      if (document.visibilityState === "visible") void load(e);
    };
    window.addEventListener(REFRESH_EVENT, onRefresh);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      window.removeEventListener(REFRESH_EVENT, onRefresh);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [options.live, options.topic, key, load]);

  return { data, error, loading, reload, setData: replaceData };
}

/** 지금 주소를 기억해 두고 로그인 화면으로 보낸다. 로그인하면 이 주소로 돌아온다 */
export function useLoginRedirect() {
  const router = useRouter();
  const pathname = usePathname();
  return useCallback(() => {
    router.replace(`/login?next=${encodeURIComponent(pathname || "/rooms")}`);
  }, [router, pathname]);
}

/** 로그인한 사용자. 로그인 안 했으면 로그인 화면으로 보낸다 */
export function useMe() {
  return useApi<UserResponse>("me", api.me);
}

/**
 * 로그인 뒤 돌아갈 주소. 다른 사이트로 가지 않게 우리 주소만 받는다.
 * "/\evil.com"이나 탭·줄바꿈이 섞인 주소는 브라우저가 "//evil.com"(다른 사이트)으로 읽는다.
 * 글자를 하나씩 막는 대신 브라우저와 같은 규칙으로 주소를 풀어 보고, 우리 사이트를 벗어나면 받지 않는다.
 * 푸는 과정에서 "/..//evil.com"이 "//evil.com"이 되듯 새 주소가 생길 수 있어서, 들어온 값이 아니라 돌려줄 값을 한 번 더 확인한다.
 * 다시 풀 때는 다른 가짜 주소를 기준으로 쓴다. 같은 기준이면 "/..//chakchak.invalid/x"처럼 기준 주소를 흉내 낸 값이 통과한다.
 */
export function safeNext(next: string | null, fallback = "/rooms"): string {
  if (!next || !next.startsWith("/")) return fallback;
  const base = "http://chakchak.invalid";
  const recheckBase = "https://recheck.invalid";
  try {
    const url = new URL(next, base);
    if (url.origin !== base) return fallback;
    const path = url.pathname + url.search + url.hash;
    if (path.startsWith("//") || new URL(path, recheckBase).origin !== recheckBase) return fallback;
    return path;
  } catch {
    return fallback;
  }
}

/** 화이트/블랙. 고르지 않으면 시스템 설정을 따른다. 지금 보이는 쪽("light" | "dark")과 바꾸는 함수를 준다 */
export function useTheme(): ["light" | "dark", () => void] {
  const [theme, setTheme] = useState<"light" | "dark">("light");
  useEffect(() => {
    const picked = document.documentElement.dataset.theme;
    if (picked === "dark" || picked === "light") {
      setTheme(picked);
      return;
    }
    // 고른 적이 없으면 시스템 설정을 따르고, 시스템 설정이 바뀌면 같이 바뀐다
    const media = window.matchMedia("(prefers-color-scheme: dark)");
    const sync = () => {
      if (!document.documentElement.dataset.theme) setTheme(media.matches ? "dark" : "light");
    };
    sync();
    media.addEventListener("change", sync);
    return () => media.removeEventListener("change", sync);
  }, []);
  const toggle = useCallback(() => {
    setTheme((current) => {
      const next = current === "dark" ? "light" : "dark";
      document.documentElement.dataset.theme = next;
      try {
        localStorage.setItem("theme", next);
      } catch {
        // 저장이 막혀 있어도 이번 화면에서는 바뀐다
      }
      return next;
    });
  }, []);
  return [theme, toggle];
}
