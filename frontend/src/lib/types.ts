// 백엔드 DTO를 그대로 옮긴 타입. 시각은 오프셋 없는 한국 시각 문자열("2026-11-23T14:05:12.123456"),
// 날짜는 "YYYY-MM-DD", 일정 시간은 "HH:mm"이다.

export interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message?: string;
  data?: T;
}

// ---------- 인증, 사용자 ----------
export type AuthProvider = "LOCAL" | "GOOGLE";
export type VerificationPurpose = "SIGNUP" | "PASSWORD_RESET";

export interface AuthProvidersResponse {
  googleEnabled: boolean;
  emailVerificationRequired: boolean;
}

export interface MaskedAccountResponse {
  maskedEmail: string;
  authProvider: AuthProvider;
}

export interface FindEmailResponse {
  accounts: MaskedAccountResponse[];
}

export interface UserResponse {
  userId: number;
  email: string;
  name: string;
  createdAt: string;
}

// ---------- 방 ----------
export type RoomStatus = "SURVEYING" | "PLANNING" | "REVIEWING" | "FINALIZED" | "EXPIRED";
/**
 * 방 종류. 조율 방은 설문·안건 투표·전원 동의를 거친다. 자유 방은 그 절차 없이 PLANNING에 머물고,
 * 설문·안건 대신 메모 보드를 쓴다. 혼자 가는 여행도 자유 방으로 만든다(ADR 0002)
 */
export type RoomType = "COORDINATED" | "FREE";
export type NotJoinableReason = "LOGIN_REQUIRED" | "ALREADY_MEMBER" | "REJOIN_NOT_ALLOWED" | "ROOM_EXPIRED" | "ROOM_CAPACITY_EXCEEDED";

export interface CreateRoomRequest {
  name: string;
  destination: string;
  startDate: string;
  endDate: string;
  /** 보내지 않으면 조율 방 */
  type?: RoomType;
}

export interface InvitePreviewResponse {
  roomId: number;
  name: string;
  destination: string;
  startDate: string;
  endDate: string;
  type: RoomType;
  status: RoomStatus;
  /** 설문을 마감한 시각. SURVEYING이어도 값이 있으면 설문은 끝나고 갈린 것을 정하는 중이다 */
  surveyClosedAt: string | null;
  memberCount: number;
  joinable: boolean;
  notJoinableReason: NotJoinableReason | null;
  surveyRequired: boolean;
}

export interface JoinRoomResponse {
  roomId: number;
  memberId: number;
  surveyRequired: boolean;
}

export interface RoomSummaryResponse {
  roomId: number;
  name: string;
  destination: string;
  startDate: string;
  endDate: string;
  type: RoomType;
  status: RoomStatus;
  memberCount: number;
  opinionDeadlineAt: string | null;
  mySurveySubmitted: boolean;
}

export interface RoomListResponse {
  rooms: RoomSummaryResponse[];
}

export interface RoomMemberItem {
  memberId: number;
  name: string;
  joinedAt: string;
  surveySubmitted: boolean;
}

export interface RoomDetailResponse {
  roomId: number;
  name: string;
  destination: string;
  startDate: string;
  endDate: string;
  inviteCode: string;
  type: RoomType;
  status: RoomStatus;
  readOnly: boolean;
  opinionDeadlineAt: string | null;
  surveyClosedAt: string | null;
  finalizedAt: string | null;
  /** 요청한 사람의 방 멤버 ID. 이름은 겹칠 수 있어서 나를 찾을 때는 이 값을 쓴다 */
  myMemberId: number;
  members: RoomMemberItem[];
}

// ---------- 설문 ----------
export type StayType = "HOTEL" | "PERSONAL" | "SOCIAL" | "CUSTOM";
export type Pace = "RELAXED" | "NORMAL" | "HURRY";
export type ActivityCode = "FOOD" | "NATURE" | "ACTIVITY" | "SHOPPING" | "CULTURE";

export interface SurveyOption {
  value: string;
  label: string;
}

export interface SurveyOptionsResponse {
  stayTypes: SurveyOption[];
  paces: SurveyOption[];
  actPrefs: SurveyOption[];
  limits: {
    budgetMin: number;
    budgetMax: number;
    actPrefsMin: number;
    actPrefsMax: number;
    avoidNoteMaxLength: number;
  };
}

export interface SubmitSurveyRequest {
  budget: number | null;
  stayType: StayType | null;
  pace: Pace | null;
  actPrefs: ActivityCode[];
  avoidNote: string;
}

export interface SubmitSurveyResponse {
  surveyId: number;
  submittedAt: string;
  surveyClosed: boolean;
}

export interface SurveyMeResponse {
  surveyId: number;
  budget: number | null;
  stayType: SurveyOption | null;
  pace: SurveyOption | null;
  actPrefs: SurveyOption[];
  avoidNote: string;
  submittedAt: string;
}

// ---------- 안건(같이 정하기) ----------
// CUSTOM은 멤버가 직접 연 자유 안건이다. 주제 이름이 title이고, 같은 방에서 title이 겹치지 않는다
export type AgendaSubject = "BUDGET" | "STAY" | "PACE" | "FINAL_PLAN" | "CUSTOM";
export type AgendaStatus = "VOTING" | "RESOLVED" | "EXPIRED";

export interface MemberRef {
  memberId: number;
  name: string;
}

export interface OptionRef {
  optionId: number;
  label: string;
  value: string;
}

export interface AgendaListItem {
  agendaId: number;
  subject: AgendaSubject;
  round: number;
  title: string;
  status: AgendaStatus;
  deadlineAt: string;
  totalVoter: number;
  votedCount: number;
  eligible: boolean;
  myOptionId: number | null;
  resolvedOption: OptionRef | null;
  // 미투표자를 빼면 만장일치라 지금 이 선지로 확정할 수 있으면 그 선지 id (V-10)
  acceptableOptionId: number | null;
}

export interface CreateAgendaRequest {
  title: string;
  options: string[];
}

export interface AgendaListResponse {
  agendas: AgendaListItem[];
}

export interface AgendaOptionResult {
  optionId: number;
  label: string;
  value: string;
  voteCount: number;
  voters: MemberRef[];
  proposedBy: MemberRef | null;
}

export interface AgendaDetailResponse {
  agendaId: number;
  subject: AgendaSubject;
  round: number;
  title: string;
  status: AgendaStatus;
  deadlineAt: string;
  totalVoter: number;
  votedCount: number;
  eligible: boolean;
  myOptionId: number | null;
  // 미투표자를 빼면 만장일치라 지금 이 선지로 확정할 수 있으면 그 선지 id (V-10)
  acceptableOptionId: number | null;
  options: AgendaOptionResult[];
}

// ---------- 코멘트 ----------
export interface CommentResponse {
  commentId: number;
  memberId: number;
  name: string;
  body: string;
  createdAt: string;
}

export interface CommentListResponse {
  comments: CommentResponse[];
}

// ---------- 장소 ----------
export type PlaceStage = "COMPLEMENT" | "PARTIAL" | "FULL" | "CONFIRMED";
export type PlaceReactionType = "WANT" | "NOPE" | "ABSTAIN";
export type PlaceCategory = ActivityCode;

export interface PlaceSearchItem {
  googlePlaceId: string;
  name: string;
  address: string;
  placeType: string | null;
  /** Google 장소 종류의 한국어 이름 (예: 역사적 명소, 시장) */
  placeTypeLabel: string | null;
  googleMapsUrl: string | null;
  alreadyRegistered: boolean;
}

export interface PlaceSearchResponse {
  places: PlaceSearchItem[];
  nextPageToken: string | null;
}

export interface PlaceCandidateItem {
  placeId: number;
  googlePlaceId: string;
  name: string;
  address: string;
  placeType: string | null;
  /** 장소 종류. 서버가 placeType을 5종으로 묶어 준다. 표에 없는 종류면 null */
  category?: { value: PlaceCategory; label: string } | null;
  stage: PlaceStage;
  agreeCount: number;
  agreedBy: MemberRef[];
  nopeCount: number;
  nopedBy: MemberRef[];
  abstainCount: number;
  suggestedBy: MemberRef;
  confirmedAt: string | null;
  votingDeadlineAt: string | null;
  deadlineProcessedAt: string | null;
  canConfirm: boolean;
  /** 코멘트 수 */
  commentCount: number;
}

export interface PlaceBoardResponse {
  activeMemberCount: number;
  limit: number;
  candidates: PlaceCandidateItem[];
}

export interface PlaceDetailResponse {
  placeId: number;
  googlePlaceId: string;
  name: string;
  category: { value: PlaceCategory; label: string } | null;
  address: string;
  googleMapsUrl: string | null;
  stage: PlaceStage;
  agreeCount: number;
  abstainCount: number;
  activeMemberCount: number;
  suggestedBy: MemberRef;
  registeredAt: string;
  confirmedAt: string | null;
  votingDeadlineAt: string | null;
  deadlineProcessedAt: string | null;
  canConfirm: boolean;
  reactions: {
    memberId: number;
    name: string;
    reaction: { value: PlaceReactionType; label: string } | null;
  }[];
  commentCount: number;
}

export interface PlaceConfirmResponse {
  placeId: number;
  confirmedAt: string;
}

// ---------- 일정 ----------
export interface ScheduleItemResponse {
  itemId: number;
  placeId: number;
  name: string;
  address: string;
  startTime: string | null;
  memo: string | null;
}

export interface DaySnapshot {
  scheduleDayId: number;
  dayIndex: number;
  date: string;
  version: number;
  items: ScheduleItemResponse[];
}

export interface ScheduleBoardResponse {
  roomStatus: RoomStatus;
  days: DaySnapshot[];
}

export interface AddItemRequest {
  placeId: number;
  afterItemId: number | null;
  startTime: string | null;
  memo: string | null;
  dayVersion: number;
}

export interface AddItemResponse {
  itemId: number;
  day: DaySnapshot;
}

export type ScheduleWarning = "TIME_ORDER_MISMATCH";

/** 두 날을 맞바꾼 결과. 바뀐 두 날이 일차 순서로 온다 */
export interface SwapDayResponse {
  days: DaySnapshot[];
}

export interface DayChangeResponse {
  /** 바뀐 날. 블록을 옮겼으면 블록이 지금 놓인 날 */
  day: DaySnapshot;
  /** 블록을 다른 날로 옮겼을 때만 온다. 블록이 떠난 날 */
  fromDay?: DaySnapshot;
  warnings?: ScheduleWarning[];
}

// ---------- 메모 보드 (자유 방) ----------
/** 메모 카테고리를 만든 멤버, 메모를 쓴 멤버. 방을 나간 멤버도 이름이 그대로 온다 */
export interface MemoMember {
  memberId: number;
  name: string;
}

export interface MemoResponse {
  memoId: number;
  categoryId: number;
  content: string;
  writtenBy: MemoMember;
  createdAt: string;
  modifiedAt: string;
  /** 처음 0, 내용이 바뀔 때마다 1씩 오른다. 고칠 때 그대로 보내서 다른 멤버가 먼저 고쳤는지 서버가 확인한다 */
  version: number;
}

/** 메모 카테고리 하나와 그 안의 메모. 메모는 목록 순서가 화면 순서다 */
export interface MemoCategoryResponse {
  categoryId: number;
  name: string;
  createdBy: MemoMember;
  createdAt: string;
  modifiedAt: string;
  memos: MemoResponse[];
}

export interface MemoBoardResponse {
  categories: MemoCategoryResponse[];
}

// ---------- 변경 이력 ----------
export type EntityType =
  | "MEMBER"
  | "PLAN_ROOM"
  | "AGENDA"
  | "PLACE_CANDIDATE"
  | "SCHEDULE_ITEM"
  | "MEMO_CATEGORY"
  | "MEMO";
export type ActionStatus = "CREATE" | "UPDATE" | "DELETE" | "CONFIRM";

export interface ChangeLogItemResponse {
  logId: number;
  actor: MemberRef | null;
  entityType: EntityType;
  entityId: number;
  action: ActionStatus;
  summary: string;
  createdAt: string;
}

export type SummaryKind =
  | "MEMBER_JOINED"
  | "MEMBER_LEFT"
  | "SURVEY_CLOSED"
  | "COORDINATION_COMPLETED"
  | "AGENDA_OPENED"
  | "AGENDA_RESOLVED"
  | "AGENDA_EXPIRED"
  | "PLACE_REGISTERED"
  | "PLACE_DELETED"
  | "PLACE_STAGE_CHANGED"
  | "PLACE_CONFIRMED"
  | "PLACE_DEADLINE_PROCESSED"
  | "SCHEDULE_CHANGED"
  | "PLAN_FINALIZED"
  | "MEMO_BOARD_CHANGED";

/** 마지막으로 확인한 뒤(since) 다른 멤버와 시스템이 바꾼 것. 내가 한 일은 빠진다 */
export interface SummaryResponse {
  since: string;
  until: string;
  totalChanges: number;
  /** 종류별 묶음. 처음 바뀐 순서대로, 줄은 묶음마다 최대 5개 */
  groups: { kind: SummaryKind; count: number; lines: string[] }[];
  needsMyAction: {
    surveyNotSubmitted: boolean;
    unvotedAgendas: { agendaId: number; title: string; deadlineAt: string }[];
  };
}

export interface ChangeLogPageResponse {
  items: ChangeLogItemResponse[];
  nextCursor: number | null;
}
