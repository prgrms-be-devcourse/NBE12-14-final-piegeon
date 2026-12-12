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

@Entity
@Table(name = "memo_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemoItem extends BaseEntity {

    public static final int CONTENT_MAX_LENGTH = 500;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "memo_category_id", nullable = false)
    private MemoCategory memoCategory;

    @Column(nullable = false, length = CONTENT_MAX_LENGTH)
    private String content;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_member_id", nullable = false)
    private RoomMember member;

    // 방 잠금은 동시 요청을 직렬화할 뿐 낡은 화면의 덮어쓰기(lost update)는 막지 못해 version으로 충돌을 감지한다.
    @Column(nullable = false)
    private long version;

    private MemoItem(MemoCategory memoCategory, String content, int sortOrder, RoomMember member) {
        this.memoCategory = memoCategory;
        this.content = content;
        this.sortOrder = sortOrder;
        this.member = member;
        this.version = 0;
    }

    public static MemoItem create(
            MemoCategory memoCategory, String content, int sortOrder, RoomMember member) {
        return new MemoItem(memoCategory, validContent(content), sortOrder, member);
    }

    public boolean changeContent(String content) {
        String next = validContent(content);
        // 내용이 같으면 버전을 올리지 않아 동시 편집 중인 다른 멤버의 불필요한 충돌을 막는다.
        if (this.content.equals(next)) {
            return false;
        }
        this.content = next;
        this.version++;
        return true;
    }

    public boolean isSameVersion(long version) {
        return this.version == version;
    }

    // @NotBlank는 trim() 기준이라 전각 공백(U+3000)만 있는 입력이 통과한다. strip()으로 재검증한다.
    private static String validContent(String content) {
        String stripped = content == null ? "" : content.strip();
        if (stripped.isEmpty() || stripped.length() > CONTENT_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return stripped;
    }
}
