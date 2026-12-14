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

@Entity
@Table(name = "memo_category")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemoCategory extends BaseEntity {

    public static final int NAME_MAX_LENGTH = 30;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_id", nullable = false)
    private Room room;

    @Column(nullable = false, length = NAME_MAX_LENGTH)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_room_member_id", nullable = false)
    private RoomMember member;

    private MemoCategory(Room room, String name, int sortOrder, RoomMember member) {
        this.room = room;
        this.name = name;
        this.sortOrder = sortOrder;
        this.member = member;
    }

    public static MemoCategory create(Room room, String name, int sortOrder, RoomMember member) {
        return new MemoCategory(room, validName(name), sortOrder, member);
    }

    public void rename(String name) {
        this.name = validName(name);
    }

    // @NotBlank는 trim() 기준이라 전각 공백(U+3000)만 있는 입력이 통과한다. strip()으로 재검증한다.
    private static String validName(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > NAME_MAX_LENGTH) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return stripped;
    }
}
