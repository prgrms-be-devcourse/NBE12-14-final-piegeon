package world.chakchak.domain.place.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import world.chakchak.domain.comment.dto.CommentListResponse;
import world.chakchak.domain.comment.dto.CommentRequest;
import world.chakchak.domain.comment.dto.CommentResponse;
import world.chakchak.domain.place.dto.PlaceBoardResponse;
import world.chakchak.domain.place.dto.PlaceCandidateItem;
import world.chakchak.domain.place.dto.PlaceConfirmResponse;
import world.chakchak.domain.place.dto.PlaceDetailResponse;
import world.chakchak.domain.place.dto.PlaceReactionRequest;
import world.chakchak.domain.place.dto.RegisterPlaceRequest;
import world.chakchak.domain.place.service.PlaceCandidateService;
import world.chakchak.global.ratelimit.RateLimit;
import world.chakchak.global.ratelimit.RateLimitKey;
import world.chakchak.global.response.ApiResponse;
import world.chakchak.global.security.LoginUser;

@Tag(name = "장소 후보", description = "장소 후보 등록·칸반 보드 (P-01~P-11)")
@RestController
@RequestMapping("/api/rooms/{roomId}/place-candidates")
@RequiredArgsConstructor
public class PlaceCandidateController {

    private final PlaceCandidateService placeCandidateService;

    /** P-02 장소 후보 등록 */
    @Operation(
            summary = "장소 후보 등록 (P-02)",
            description =
                    "Google 장소 ID로 후보를 올린다. 이름, 주소, 종류는 서버가 Google에서 다시 조회한다. "
                            + "올린 사람의 '가고 싶어요'가 함께 저장된다. 조율 방이 아닌 방에서는 올리는 순간 확정된다.")
    // 한 번 부를 때마다 유료 Google 상세 조회가 나가서 사용자마다 횟수를 묶는다. 사람이 고르는 속도로는 넘지 않는다
    @RateLimit(key = RateLimitKey.USER, limit = 30, perSeconds = 60)
    @PostMapping
    public ResponseEntity<ApiResponse<PlaceCandidateItem>> register(
            @PathVariable Long roomId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody RegisterPlaceRequest request) {
        PlaceCandidateItem response =
                placeCandidateService.register(roomId, loginUser.userId(), request.googlePlaceId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("PLACE_CANDIDATE_CREATED", "장소 후보를 올렸습니다.", response));
    }

    /** P-03 장소 칸반 보드 */
    @Operation(
            summary = "장소 칸반 보드 (P-03)",
            description =
                    "방의 장소 후보를 칸과 함께 돌려준다. "
                            + "칸(확정 -> 전체 -> 부분 -> 여집합) 순서이고, 같은 칸은 가고 싶어요가 많은 순이다.")
    @GetMapping
    public ResponseEntity<ApiResponse<PlaceBoardResponse>> getBoard(
            @PathVariable Long roomId, @AuthenticationPrincipal LoginUser loginUser) {
        PlaceBoardResponse response = placeCandidateService.getBoard(roomId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("PLACE_CANDIDATES_FETCHED", response));
    }

    /** P-10 장소 상세 */
    @Operation(
            summary = "장소 상세 (P-10)",
            description =
                    "카드를 눌렀을 때 펼쳐지는 장소 정보다. 방에 남아 있는 멤버 전원의 반응(가고 싶어요, 별로예요, 아직 안 고름)과 "
                            + "댓글 수를 함께 준다.")
    @GetMapping("/{placeId}")
    public ResponseEntity<ApiResponse<PlaceDetailResponse>> getDetail(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        PlaceDetailResponse response =
                placeCandidateService.getDetail(roomId, placeId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("PLACE_CANDIDATE_FETCHED", response));
    }

    /** P-04 내 반응 정하기 */
    @Operation(
            summary = "내 반응 정하기 (P-04)",
            description = "가고 싶어요(WANT)나 별로예요(NOPE)를 누른다. 이미 누른 게 있으면 바꾼다. " + "응답은 장소 상세와 같다.")
    @PutMapping("/{placeId}/reaction")
    public ResponseEntity<ApiResponse<PlaceDetailResponse>> react(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody PlaceReactionRequest request) {
        PlaceDetailResponse response =
                placeCandidateService.react(
                        roomId, placeId, loginUser.userId(), request.reaction());
        return ResponseEntity.ok(ApiResponse.success("PLACE_REACTION_SAVED", response));
    }

    /** P-05 내 반응 지우기 */
    @Operation(
            summary = "내 반응 지우기 (P-05)",
            description = "누른 버튼을 다시 눌러 반응을 지운다. 누른 게 없어도 성공한다. 응답은 장소 상세와 같다.")
    @DeleteMapping("/{placeId}/reaction")
    public ResponseEntity<ApiResponse<PlaceDetailResponse>> cancelReaction(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        PlaceDetailResponse response =
                placeCandidateService.cancelReaction(roomId, placeId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("PLACE_REACTION_DELETED", response));
    }

    /** P-06 확정하기 */
    @Operation(
            summary = "확정하기 (P-06)",
            description = "방에 남아 있는 사람 전원이 가고 싶어요를 누른 장소를 확정한다. " + "이미 확정된 장소면 같은 응답을 돌려준다.")
    @PostMapping("/{placeId}/confirm")
    public ResponseEntity<ApiResponse<PlaceConfirmResponse>> confirm(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        PlaceConfirmResponse response =
                placeCandidateService.confirm(roomId, placeId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("PLACE_CONFIRMED", response));
    }

    /** P-07 후보 삭제 */
    @Operation(
            summary = "장소 후보 삭제 (P-07)",
            description = "방 멤버 누구나 확정 전인 후보를 지울 수 있다. 반응과 코멘트도 함께 지워지고, 같은 장소를 다시 올릴 수 있다.")
    @DeleteMapping("/{placeId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        placeCandidateService.delete(roomId, placeId, loginUser.userId());
        return ResponseEntity.ok(
                ApiResponse.successWithoutData("PLACE_CANDIDATE_DELETED", "장소 후보를 삭제했습니다."));
    }

    /**
     * P-11 장소 사진.
     *
     * <p>이미지로 보내는 리다이렉트라 공통 응답(ApiResponse)으로 감싸지 않는다(명세가 정한 예외). 에러는 다른 API처럼 공통 형식이다.
     */
    @Operation(
            summary = "장소 사진 (P-11)",
            description =
                    "Google 사진 주소로 302 리다이렉트한다. 프론트는 상세의 photoUrl을 <img src>에 그대로 넣는다. "
                            + "API 키가 브라우저에 보이지 않게 서버를 거친다.")
    @RateLimit(key = RateLimitKey.USER, limit = 300, perSeconds = 60)
    @GetMapping("/{placeId}/photo")
    public ResponseEntity<Void> getPhoto(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        String photoUri = placeCandidateService.getPhotoUri(roomId, placeId, loginUser.userId());
        // Google 정책상 사진 주소는 오래 저장하지 않는다. 대신 브라우저가 1시간 동안 다시 묻지 않게 해서 호출 수를 줄인다
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(photoUri))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .build();
    }

    /** P-08 장소 코멘트 목록 */
    @Operation(summary = "장소 코멘트 목록 (P-08)", description = "장소 후보에 달린 코멘트를 오래된 순으로 돌려준다.")
    @GetMapping("/{placeId}/comments")
    public ResponseEntity<ApiResponse<CommentListResponse>> getComments(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser) {
        CommentListResponse response =
                placeCandidateService.getComments(roomId, placeId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("COMMENTS_FETCHED", response));
    }

    /** P-09 장소 코멘트 작성 */
    @Operation(
            summary = "장소 코멘트 작성 (P-09)",
            description = "장소 후보에 코멘트를 남긴다. 확정된 장소에도 남길 수 있고, 방이 확정·만료되면 남길 수 없다.")
    @PostMapping("/{placeId}/comments")
    public ResponseEntity<ApiResponse<CommentResponse>> addComment(
            @PathVariable Long roomId,
            @PathVariable Long placeId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody CommentRequest request) {
        CommentResponse response =
                placeCandidateService.addComment(roomId, placeId, loginUser.userId(), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("COMMENT_CREATED", "코멘트를 남겼습니다.", response));
    }
}
