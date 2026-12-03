package world.chakchak.domain.memo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.global.entity.BaseEntity;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

/**
 * 메모 카테고리 안에 멤버가 남기는 메모. (테이블 memo_item, V24)
 *
 * <p>화면 순서는 sortOrder 오름차순이고, 같은 메모 카테고리 안에서 순서값은 겹치지 않는다(DB UNIQUE). 장소 후보나 안건에 다는 코멘트와는 다른 개념이다.
 * version은 내용이 바뀔 때마다 1씩 오르고, 수정 요청의 version과 비교해 두 사람이 동시에 고친 경우를 막는다(일정의 ScheduleDay와 같은 방식).
 */
@Entity
@Table(name = "memo_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemoItem extends BaseEntity {

    /** 내용 최대 길이. 요청 DTO의 @Size(max = 500)와 같다. */
    public static final int CONTENT_MAX_LENGTH = 500;

    // 메모가 놓인 메모 카테고리
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "memo_category_id", nullable = false)
    private MemoCategory memoCategory;

    @Column(nullable = false, length = CONTENT_MAX_LENGTH)
    private String content;

    // 순서값. 같은 메모 카테고리에 같은 값은 하나만 (DB UNIQUE). 1000 간격
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    // 쓴 멤버
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_member_id", nullable = false)
    private RoomMember member;

    // 처음 0, 내용이 바뀔 때마다 +1 (V28)
    @Column(nullable = false)
    private long version;

    private MemoItem(MemoCategory memoCategory, String content, int sortOrder, RoomMember member) {
        this.memoCategory = memoCategory;
        this.content = content;
        this.sortOrder = sortOrder;
        this.member = member;
        this.version = 0;
    }

    /**
     * 메모를 만든다. 내용은 앞뒤 공백을 지운 뒤 1~500자여야 한다.
     *
     * @throws BusinessException 내용이 비었거나 500자를 넘으면 INVALID_INPUT
     */
    public static MemoItem create(
            MemoCategory memoCategory, String content, int sortOrder, RoomMember member) {
        return new MemoItem(memoCategory, validContent(content), sortOrder, member);
    }

    /**
     * 내용을 바꾼다. 규칙은 만들 때와 같다. 실제로 바뀌었을 때만 버전을 1 올린다. 같은 내용으로 저장했는데 버전을 올리면 같은 메모를 고치던 다른 멤버가 쓸데없이
     * 충돌을 맞기 때문이다.
     *
     * @return 내용이 바뀌었으면 true
     * @throws BusinessException 내용이 비었거나 500자를 넘으면 INVALID_INPUT
     */
    public boolean changeContent(String content) {
        String next = validContent(content);
        if (this.content.equals(next)) {
            return false;
        }
        this.content = next;
        this.version++;
        return true;
    }

    /** 요청이 본 버전이 지금 버전과 같은지. 다르면 service가 MEMO_VERSION_CONFLICT를 던진다. */
    public boolean isSameVersion(long version) {
        return this.version == version;
    }

    // @NotBlank는 trim() 기준이라 전각 공백(U+3000)만 있는 값이 통과한다. strip()한 뒤 다시 확인한다
    private static String validContent(String content) {
        String stripped = content == null ? "" : content.strip();
        if (stripped.isEmpty() || stripped.length() > CONTENT_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return stripped;
    }
}
