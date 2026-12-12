import type {
  AddItemRequest,
  AddItemResponse,
  AgendaDetailResponse,
  AgendaListResponse,
  AuthProvidersResponse,
  CreateAgendaRequest,
  ApiEnvelope,
  ChangeLogPageResponse,
  CommentListResponse,
  CommentResponse,
  CreateRoomRequest,
  DayChangeResponse,
  FindEmailResponse,
  InvitePreviewResponse,
  JoinRoomResponse,
  MemoBoardResponse,
  MemoCategoryResponse,
  MemoResponse,
  PlaceBoardResponse,
  PlaceCandidateItem,
  PlaceConfirmResponse,
  PlaceDetailResponse,
  PlaceReactionType,
  PlaceSearchResponse,
  RoomDetailResponse,
  RoomListResponse,
  ScheduleBoardResponse,
  SwapDayResponse,
  SubmitSurveyRequest,
  SubmitSurveyResponse,
  SummaryResponse,
  SurveyMeResponse,
  SurveyOptionsResponse,
  UserResponse,
  VerificationPurpose,
} from "./types";

/** 백엔드가 돌려준 실패. code는 ErrorCode 이름(예: "SCHEDULE_VERSION_CONFLICT"), data는 에러마다 다른 추가 정보 */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly data?: unknown,
  ) {
    super(message);
  }
}

type Method = "GET" | "POST" | "PUT" | "PATCH" | "DELETE";

/**
 * 같은 주소의 /api로 요청하고 공통 응답(ApiResponse)에서 data만 꺼낸다.
 * 실패하면 ApiError를 던진다. 본문이 없는 응답(204 등)은 undefined.
 */
async function request<T>(method: Method, path: string, body?: unknown): Promise<T> {
  let res: Response;
  try {
    res = await fetch(path, {
      method,
      credentials: "same-origin",
      headers: body === undefined ? undefined : { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "NETWORK_ERROR", "서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
  }

  const text = await res.text();
  let envelope: ApiEnvelope<T> | null = null;
  if (text) {
    try {
      envelope = JSON.parse(text) as ApiEnvelope<T>;
    } catch {
      envelope = null;
    }
  }

  if (!res.ok || (envelope && envelope.success === false)) {
    throw new ApiError(
      res.status,
      envelope?.code ?? "INTERNAL_ERROR",
      envelope?.message ?? "요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.",
      envelope?.data,
    );
  }
  return envelope?.data as T;
}

const get = <T>(path: string) => request<T>("GET", path);
const post = <T>(path: string, body?: unknown) => request<T>("POST", path, body ?? undefined);
const put = <T>(path: string, body?: unknown) => request<T>("PUT", path, body);
const patch = <T>(path: string, body?: unknown) => request<T>("PATCH", path, body);
const del = <T>(path: string) => request<T>("DELETE", path);

const room = (roomId: number | string) => `/api/rooms/${roomId}`;

export const api = {
  // 인증
  authProviders: () => get<AuthProvidersResponse>("/api/auth/providers"),
  sendVerificationCode: (email: string, purpose: VerificationPurpose) =>
    post<void>("/api/auth/email-verifications", { email, purpose }),
  confirmVerificationCode: (email: string, purpose: VerificationPurpose, code: string) =>
    post<void>("/api/auth/email-verifications/confirm", { email, purpose, code }),
  confirmPasswordReset: (email: string, code: string, newPassword: string) =>
    post<void>("/api/auth/password-reset/confirm", { email, code, newPassword }),
  findEmail: (name: string) => post<FindEmailResponse>("/api/auth/find-email", { name }),
  signup: (email: string, name: string, password: string) =>
    post<UserResponse>("/api/auth/signup", { email, name, password }),
  login: (email: string, password: string) =>
    post<UserResponse>("/api/auth/login", { email, password }),
  logout: () => post<void>("/api/auth/logout"),
  me: () => get<UserResponse>("/api/users/me"),

  // 방
  rooms: () => get<RoomListResponse>("/api/rooms"),
  createRoom: (req: CreateRoomRequest) => post<RoomDetailResponse>("/api/rooms", req),
  room: (roomId: number | string) => get<RoomDetailResponse>(room(roomId)),
  invitePreview: (code: string) =>
    get<InvitePreviewResponse>(`/api/rooms/invites/${encodeURIComponent(code)}`),
  join: (code: string) =>
    post<JoinRoomResponse>(`/api/rooms/invites/${encodeURIComponent(code)}/join`),
  summary: (roomId: number | string) => get<SummaryResponse>(`${room(roomId)}/summary`),
  seen: (roomId: number | string, seenUntil: string) =>
    post<void>(`${room(roomId)}/seen`, { seenUntil }),
  leave: (roomId: number | string) => del<void>(`${room(roomId)}/members/me`),

  // 설문
  surveyOptions: () => get<SurveyOptionsResponse>("/api/survey-options"),
  submitSurvey: (roomId: number | string, req: SubmitSurveyRequest) =>
    post<SubmitSurveyResponse>(`${room(roomId)}/survey`, req),
  mySurvey: (roomId: number | string) => get<SurveyMeResponse>(`${room(roomId)}/survey/me`),
  memberSurvey: (roomId: number | string, memberId: number | string) =>
    get<SurveyMeResponse>(`${room(roomId)}/survey/members/${memberId}`),

  // 같이 정하기
  agendas: (roomId: number | string) => get<AgendaListResponse>(`${room(roomId)}/agendas`),
  createAgenda: (roomId: number | string, req: CreateAgendaRequest) =>
    post<AgendaDetailResponse>(`${room(roomId)}/agendas`, req),
  agenda: (roomId: number | string, agendaId: number) =>
    get<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}`),
  vote: (roomId: number | string, agendaId: number, optionId: number, comment?: string) =>
    put<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/vote`, {
      optionId,
      comment: comment || null,
    }),
  cancelVote: (roomId: number | string, agendaId: number) =>
    del<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/vote`),
  agendaComments: (roomId: number | string, agendaId: number) =>
    get<CommentListResponse>(`${room(roomId)}/agendas/${agendaId}/comments`),
  addAgendaComment: (roomId: number | string, agendaId: number, body: string) =>
    post<CommentResponse>(`${room(roomId)}/agendas/${agendaId}/comments`, { body }),
  addBudgetOption: (roomId: number | string, agendaId: number, amount: number) =>
    post<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/options`, { amount }),
  deleteOption: (roomId: number | string, agendaId: number, optionId: number) =>
    del<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/options/${optionId}`),
  nextRound: (roomId: number | string, agendaId: number) =>
    post<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/next-round`),
  acceptAgenda: (roomId: number | string, agendaId: number) =>
    post<AgendaDetailResponse>(`${room(roomId)}/agendas/${agendaId}/accept`),
  openFinalReview: (roomId: number | string) =>
    post<AgendaDetailResponse>(`${room(roomId)}/final-review`),

  // 장소
  searchPlaces: (roomId: number | string, query: string) =>
    get<PlaceSearchResponse>(`${room(roomId)}/places/search?query=${encodeURIComponent(query)}`),
  registerPlace: (roomId: number | string, googlePlaceId: string) =>
    post<PlaceCandidateItem>(`${room(roomId)}/place-candidates`, { googlePlaceId }),
  placeBoard: (roomId: number | string) =>
    get<PlaceBoardResponse>(`${room(roomId)}/place-candidates`),
  place: (roomId: number | string, placeId: number) =>
    get<PlaceDetailResponse>(`${room(roomId)}/place-candidates/${placeId}`),
  react: (roomId: number | string, placeId: number, reaction: Exclude<PlaceReactionType, "ABSTAIN">) =>
    put<PlaceDetailResponse>(`${room(roomId)}/place-candidates/${placeId}/reaction`, { reaction }),
  cancelReaction: (roomId: number | string, placeId: number) =>
    del<PlaceDetailResponse>(`${room(roomId)}/place-candidates/${placeId}/reaction`),
  confirmPlace: (roomId: number | string, placeId: number) =>
    post<PlaceConfirmResponse>(`${room(roomId)}/place-candidates/${placeId}/confirm`),
  deletePlace: (roomId: number | string, placeId: number) =>
    del<void>(`${room(roomId)}/place-candidates/${placeId}`),
  placeComments: (roomId: number | string, placeId: number) =>
    get<CommentListResponse>(`${room(roomId)}/place-candidates/${placeId}/comments`),
  addPlaceComment: (roomId: number | string, placeId: number, body: string) =>
    post<CommentResponse>(`${room(roomId)}/place-candidates/${placeId}/comments`, { body }),

  // 일정
  schedule: (roomId: number | string) => get<ScheduleBoardResponse>(`${room(roomId)}/schedule`),
  addItem: (roomId: number | string, dayId: number, req: AddItemRequest) =>
    post<AddItemResponse>(`${room(roomId)}/schedule-days/${dayId}/items`, req),
  moveItem: (
    roomId: number | string,
    itemId: number,
    afterItemId: number | null,
    dayVersion: number,
    /** 다른 날로 옮길 때만 넣는다. 옮겨 갈 날의 id와, 보드에서 받은 그날의 version */
    target?: { dayId: number; dayVersion: number },
  ) =>
    patch<DayChangeResponse>(`${room(roomId)}/schedule-items/${itemId}/position`, {
      afterItemId,
      dayVersion,
      // target이 없으면 undefined라 JSON에서 빠지고, 서버는 같은 날 안에서 옮긴다
      targetDayId: target?.dayId,
      targetDayVersion: target?.dayVersion,
    }),
  /** 두 날의 일정을 통째로 맞바꾼다. 두 날 모두 보드에서 받은 version을 보낸다 */
  swapDays: (roomId: number | string, dayId: number, dayVersion: number, other: { dayId: number; dayVersion: number }) =>
    patch<SwapDayResponse>(`${room(roomId)}/schedule-days/${dayId}/position`, {
      dayVersion,
      otherDayId: other.dayId,
      otherDayVersion: other.dayVersion,
    }),
  updateItem: (
    roomId: number | string,
    itemId: number,
    startTime: string | null,
    memo: string | null,
    dayVersion: number,
  ) =>
    patch<DayChangeResponse>(`${room(roomId)}/schedule-items/${itemId}`, {
      startTime,
      memo,
      dayVersion,
    }),
  deleteItem: (roomId: number | string, itemId: number, dayVersion: number) =>
    del<DayChangeResponse>(`${room(roomId)}/schedule-items/${itemId}?dayVersion=${dayVersion}`),

  // 메모 보드 (자유 방). 조율 방에서는 모두 409 ROOM_TYPE_NOT_SUPPORTED
  memoBoard: (roomId: number | string) => get<MemoBoardResponse>(`${room(roomId)}/memo-board`),
  addMemoCategory: (roomId: number | string, name: string) =>
    post<MemoCategoryResponse>(`${room(roomId)}/memo-categories`, { name }),
  renameMemoCategory: (roomId: number | string, categoryId: number, name: string) =>
    patch<MemoCategoryResponse>(`${room(roomId)}/memo-categories/${categoryId}`, { name }),
  deleteMemoCategory: (roomId: number | string, categoryId: number) =>
    del<void>(`${room(roomId)}/memo-categories/${categoryId}`),
  addMemo: (roomId: number | string, categoryId: number, content: string) =>
    post<MemoResponse>(`${room(roomId)}/memo-categories/${categoryId}/memos`, { content }),
  // version은 고치기 시작할 때 본 메모의 버전. 그사이 다른 멤버가 고쳤으면 409 MEMO_VERSION_CONFLICT
  updateMemo: (roomId: number | string, memoId: number, content: string, version: number) =>
    patch<MemoResponse>(`${room(roomId)}/memos/${memoId}`, { content, version }),
  deleteMemo: (roomId: number | string, memoId: number) => del<void>(`${room(roomId)}/memos/${memoId}`),

  // 변경 이력
  changeLogs: (roomId: number | string, cursor?: number | null, size = 20) =>
    get<ChangeLogPageResponse>(
      `${room(roomId)}/change-logs?size=${size}${cursor ? `&cursor=${cursor}` : ""}`,
    ),
};

/** 화면에 띄울 에러 문구. 백엔드 message가 있으면 그대로 쓴다 */
export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) return e.message;
  return "알 수 없는 오류가 났어요. 잠시 후 다시 시도해 주세요.";
}
