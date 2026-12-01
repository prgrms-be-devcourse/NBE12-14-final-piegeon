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
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.global.entity.BaseEntity;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

/**
 * 메모 보드에서 메모를 묶는 메모 카테고리. (테이블 memo_category, V23)
 *
 * <p>조율 방이 아닌 방에만 있다. 화면 순서는 sortOrder 오름차순이고, 같은 방 안에서 순서값은 겹치지 않는다(DB UNIQUE). 이름은 겹쳐도 된다. 같은 방의
 * 활동 멤버면 누구나 이름을 고치고 지울 수 있다.
 */
@Entity
@Table(name = "memo_category")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemoCategory extends BaseEntity {

    /** 이름 최대 길이. 요청 DTO의 @Size(max = 30)와 같다. */
    public static final int NAME_MAX_LENGTH = 30;

    // 메모 카테고리가 속한 방
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_id", nullable = false)
    private Room room;

    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    // 순서값. 같은 방에 같은 값은 하나만 (DB UNIQUE). 1000 간격
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    // 만든 멤버
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_member_id", nullable = false)
    private RoomMember member;

    private MemoCategory(Room room, String name, int sortOrder, RoomMember member) {
        this.room = room;
        this.name = name;
        this.sortOrder = sortOrder;
        this.member = member;
    }

    /**
     * 메모 카테고리를 만든다. 이름은 앞뒤 공백을 지운 뒤 1~30자여야 한다.
     *
     * @throws BusinessException 이름이 비었거나 30자를 넘으면 INVALID_INPUT
     */
    public static MemoCategory create(Room room, String name, int sortOrder, RoomMember member) {
        return new MemoCategory(room, validName(name), sortOrder, member);
    }

    /**
     * 이름을 바꾼다. 규칙은 만들 때와 같다.
     *
     * @throws BusinessException 이름이 비었거나 30자를 넘으면 INVALID_INPUT
     */
    public void rename(String name) {
        this.name = validName(name);
    }

    // @NotBlank는 trim() 기준이라 전각 공백(U+3000)만 있는 값이 통과한다. strip()한 뒤 다시 확인한다
    private static String validName(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > NAME_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return stripped;
    }
}
