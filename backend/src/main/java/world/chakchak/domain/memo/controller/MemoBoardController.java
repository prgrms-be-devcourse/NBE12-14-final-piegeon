package world.chakchak.domain.memo.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import world.chakchak.domain.memo.dto.MemoBoardResponse;
import world.chakchak.domain.memo.dto.MemoCategoryRequest;
import world.chakchak.domain.memo.dto.MemoCategoryResponse;
import world.chakchak.domain.memo.dto.MemoRequest;
import world.chakchak.domain.memo.dto.MemoResponse;
import world.chakchak.domain.memo.dto.UpdateMemoRequest;
import world.chakchak.domain.memo.service.MemoBoardService;
import world.chakchak.global.response.ApiResponse;
import world.chakchak.global.security.LoginUser;

@Tag(name = "메모 보드", description = "조율 방이 아닌 방의 메모 카테고리와 메모")
@RestController
@RequestMapping("/api/rooms/{roomId}")
@RequiredArgsConstructor
public class MemoBoardController {

    private final MemoBoardService memoBoardService;

    @Operation(summary = "메모 보드 조회", description = "메모 카테고리와 그 안의 메모를 순서대로 돌려준다. 조율 방에서는 쓸 수 없다.")
    @GetMapping("/memo-board")
    public ResponseEntity<ApiResponse<MemoBoardResponse>> getBoard(
            @PathVariable Long roomId, @AuthenticationPrincipal LoginUser loginUser) {
        MemoBoardResponse response = memoBoardService.getBoard(roomId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.success("MEMO_BOARD_FETCHED", response));
    }

    @Operation(summary = "메모 카테고리 추가", description = "메모 카테고리를 맨 뒤에 추가한다. 방마다 10개까지다.")
    @PostMapping("/memo-categories")
    public ResponseEntity<ApiResponse<MemoCategoryResponse>> addCategory(
            @PathVariable Long roomId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody MemoCategoryRequest request) {
        MemoCategoryResponse response =
                memoBoardService.addCategory(roomId, loginUser.userId(), request.name());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("MEMO_CATEGORY_CREATED", response));
    }

    @Operation(summary = "메모 카테고리 이름 수정", description = "다른 멤버가 만든 메모 카테고리도 고칠 수 있다.")
    @PatchMapping("/memo-categories/{categoryId}")
    public ResponseEntity<ApiResponse<MemoCategoryResponse>> renameCategory(
            @PathVariable Long roomId,
            @PathVariable Long categoryId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody MemoCategoryRequest request) {
        MemoCategoryResponse response =
                memoBoardService.renameCategory(
                        roomId, categoryId, loginUser.userId(), request.name());
        return ResponseEntity.ok(ApiResponse.success("MEMO_CATEGORY_UPDATED", response));
    }

    @Operation(summary = "메모 카테고리 삭제", description = "그 안의 메모도 함께 지운다.")
    @DeleteMapping("/memo-categories/{categoryId}")
    public ResponseEntity<ApiResponse<Void>> deleteCategory(
            @PathVariable Long roomId,
            @PathVariable Long categoryId,
            @AuthenticationPrincipal LoginUser loginUser) {
        memoBoardService.deleteCategory(roomId, categoryId, loginUser.userId());
        return ResponseEntity.ok(
                ApiResponse.successWithoutData("MEMO_CATEGORY_DELETED", "메모 카테고리를 삭제했습니다."));
    }

    @Operation(summary = "메모 추가", description = "메모 카테고리의 맨 뒤에 메모를 추가한다. 메모 카테고리마다 50개까지다.")
    @PostMapping("/memo-categories/{categoryId}/memos")
    public ResponseEntity<ApiResponse<MemoResponse>> addMemo(
            @PathVariable Long roomId,
            @PathVariable Long categoryId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody MemoRequest request) {
        MemoResponse response =
                memoBoardService.addMemo(roomId, categoryId, loginUser.userId(), request.content());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("MEMO_CREATED", response));
    }

    @Operation(
            summary = "메모 내용 수정",
            description =
                    "다른 멤버가 쓴 메모도 고칠 수 있다. 고치기 시작할 때 받은 version을 함께 보내고, 그사이 다른 멤버가 먼저 고쳤으면 409"
                            + " MEMO_VERSION_CONFLICT와 지금 버전을 돌려준다.")
    @PatchMapping("/memos/{memoId}")
    public ResponseEntity<ApiResponse<MemoResponse>> updateMemo(
            @PathVariable Long roomId,
            @PathVariable Long memoId,
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody UpdateMemoRequest request) {
        MemoResponse response =
                memoBoardService.updateMemo(
                        roomId, memoId, loginUser.userId(), request.content(), request.version());
        return ResponseEntity.ok(ApiResponse.success("MEMO_UPDATED", response));
    }

    @Operation(summary = "메모 삭제", description = "다른 멤버가 쓴 메모도 지울 수 있다.")
    @DeleteMapping("/memos/{memoId}")
    public ResponseEntity<ApiResponse<Void>> deleteMemo(
            @PathVariable Long roomId,
            @PathVariable Long memoId,
            @AuthenticationPrincipal LoginUser loginUser) {
        memoBoardService.deleteMemo(roomId, memoId, loginUser.userId());
        return ResponseEntity.ok(ApiResponse.successWithoutData("MEMO_DELETED", "메모를 삭제했습니다."));
    }
}
